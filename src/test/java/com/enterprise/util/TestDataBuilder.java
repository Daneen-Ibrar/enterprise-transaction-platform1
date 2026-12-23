package com.enterprise.util;

import com.enterprise.identity.AppUser;
import com.enterprise.identity.Role;
import com.enterprise.identity.RoleRepository;
import com.enterprise.identity.UserRepository;
import com.enterprise.invoice.Invoice;
import com.enterprise.invoice.InvoiceRepository;
import com.enterprise.tenant.Tenant;
import com.enterprise.tenant.TenantContext;
import com.enterprise.tenant.TenantRepository;
import com.enterprise.transaction.Transaction;
import com.enterprise.transaction.TransactionRepository;
import com.enterprise.transaction.TransactionStatus;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.UUID;

@Component
public class TestDataBuilder {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final InvoiceRepository invoiceRepository;
    private final TransactionRepository transactionRepository;
    private final PasswordEncoder passwordEncoder;

    @PersistenceContext
    private EntityManager entityManager;

    public TestDataBuilder(TenantRepository tenantRepository,
                           UserRepository userRepository,
                           RoleRepository roleRepository,
                           InvoiceRepository invoiceRepository,
                           TransactionRepository transactionRepository,
                           PasswordEncoder passwordEncoder) {
        this.tenantRepository = tenantRepository;
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.invoiceRepository = invoiceRepository;
        this.transactionRepository = transactionRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Tenant createTenant(String prefix) {
        Tenant t = new Tenant();
        t.setName(prefix + "_" + UUID.randomUUID().toString().substring(0, 8));
        t.setActive(true);
        t.setBaseCurrency("GBP");
        t.setSubscriptionStatus("TRIAL");
        return tenantRepository.save(t);
    }

    @Transactional
    public AppUser createUser(String email, String roleName, Tenant tenant) {
        Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> new RuntimeException("Role not found: " + roleName));

        AppUser user = new AppUser();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode("test-password"));
        user.setActive(true);
        user.setTenantId(tenant.getId());
        user.setRoles(Set.of(role));
        return userRepository.save(user);
    }

    @Transactional
    public Invoice createInvoiceApproved(Long merchantId,
                                         String customerEmail,
                                         BigDecimal amount,
                                         String description) {
        Long tenantId = TenantContext.getRequiredTenantId();
        Invoice inv = new Invoice(amount, description, customerEmail, merchantId);
        inv.setCurrency("GBP");
        inv.setStatus("APPROVED");
        inv.setRequiresApproval(false);
        inv.setTenantId(tenantId);
        inv.setRiskLevel("GREEN");
        inv.setCreatedAt(LocalDateTime.now());
        inv.setTotalWithTax(amount);
        return invoiceRepository.save(inv);
    }

    @Transactional
    public Transaction createSettledTransaction(Long tenantId, Long invoiceId,
                                                Long customerId, Long merchantId,
                                                BigDecimal amount, String idempotencyKey) {
        Transaction tx = new Transaction(invoiceId, customerId, merchantId,
                amount, idempotencyKey);
        tx.setTenantId(tenantId);
        tx.setStatus(TransactionStatus.SETTLED);
        return transactionRepository.save(tx);
    }

    /**
     * Single-statement cascade wipe. Truncates tenant + every table that
     * transitively references tenant (app_user, invoice, transaction,
     * circuit_breaker_state, webhook_config, customer_profile, ... ~30 tables),
     * and resets identity sequences so IDs are deterministic between tests.
     *
     * Avoids the whack-a-mole of enumerating repos per FK table.
     */
    @Transactional
    public void cleanup() {
        entityManager
                .createNativeQuery("TRUNCATE TABLE tenant RESTART IDENTITY CASCADE")
                .executeUpdate();
    }
}