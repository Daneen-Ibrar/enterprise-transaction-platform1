package com.enterprise.api.v1;

import com.enterprise.apikey.ApiKeyService;
import com.enterprise.identity.AppUser;
import com.enterprise.identity.UserRepository;
import com.enterprise.integration.BaseIntegrationTest;
import com.enterprise.invoice.Invoice;
import com.enterprise.invoice.InvoiceRepository;
import com.enterprise.invoice.InvoiceService;
import com.enterprise.tenant.Tenant;
import com.enterprise.tenant.TenantContext;
import com.enterprise.transaction.PaymentRequest;
import com.enterprise.util.TestDataBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * API contract tests for POST /api/payments.
 *
 * This endpoint is on the API filter chain (stateless, requires X-API-Key).
 * Tests must send a valid API key for the authenticated merchant.
 */
public class ApiContractTest extends BaseIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TestDataBuilder testDataBuilder;
    @Autowired private InvoiceService invoiceService;
    @Autowired private InvoiceRepository invoiceRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ApiKeyService apiKeyService;

    private Tenant tenant;
    private AppUser customer;
    private AppUser merchant;
    private Invoice invoice;
    private String validApiKey;

    @BeforeEach
    void setUp() {
        String uniqueId = UUID.randomUUID().toString();
        tenant = testDataBuilder.createTenant("ApiContractTest_" + uniqueId);
        customer = testDataBuilder.createUser(
                "customer_" + uniqueId + "@apicontract.com", "CUSTOMER", tenant);
        merchant = testDataBuilder.createUser(
                "merchant_" + uniqueId + "@apicontract.com", "MERCHANT", tenant);
        TenantContext.setTenantId(tenant.getId());

        invoice = invoiceService.createInvoice(
                BigDecimal.valueOf(100.00),
                "Test invoice",
                customer.getEmail(),
                merchant.getId(),
                false,
                "GBP"
        );
        invoice.setStatus("APPROVED");
        invoice = invoiceRepository.save(invoice);

        // Create API key for the merchant — needed to hit /api/payments
        validApiKey = apiKeyService.generateApiKeyWithPlaintext(merchant, "test-key").plaintext();
    }

    private PaymentRequest paymentRequest(Long invoiceId, BigDecimal amount, String currency) {
        PaymentRequest r = new PaymentRequest();
        r.setInvoiceId(invoiceId);
        r.setCustomerId(customer.getId());
        r.setMerchantId(merchant.getId());
        r.setAmount(amount);
        r.setCurrency(currency);
        r.setDescription("Test payment");
        return r;
    }

    @Test
    void shouldReturn400WhenIdempotencyKeyMissing() throws Exception {
        TenantContext.setTenantId(tenant.getId());
        PaymentRequest request = paymentRequest(invoice.getId(), BigDecimal.valueOf(100.00), "GBP");

        mockMvc.perform(post("/api/payments")
                        .header("X-API-Key", validApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn400WhenAmountDoesNotMatchInvoice() throws Exception {
        TenantContext.setTenantId(tenant.getId());
        PaymentRequest request = paymentRequest(invoice.getId(), BigDecimal.valueOf(200.00), "GBP");

        mockMvc.perform(post("/api/payments")
                        .header("X-API-Key", validApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldReturn200WhenPaymentSuccessful() throws Exception {
        TenantContext.setTenantId(tenant.getId());
        PaymentRequest request = paymentRequest(invoice.getId(), BigDecimal.valueOf(100.00), "GBP");

        mockMvc.perform(post("/api/payments")
                        .header("X-API-Key", validApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").exists())
                .andExpect(jsonPath("$.status").value("SETTLED"));
    }

    @Test
    void shouldReturn404WhenInvoiceNotFound() throws Exception {
        TenantContext.setTenantId(tenant.getId());
        PaymentRequest request = paymentRequest(99999L, BigDecimal.valueOf(100.00), "GBP");

        mockMvc.perform(post("/api/payments")
                        .header("X-API-Key", validApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldReturnBadRequestWhenCurrencyInvalid() throws Exception {
        TenantContext.setTenantId(tenant.getId());
        PaymentRequest request = paymentRequest(invoice.getId(), BigDecimal.valueOf(100.00), "XYZ");

        mockMvc.perform(post("/api/payments")
                        .header("X-API-Key", validApiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", UUID.randomUUID().toString())
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }
}