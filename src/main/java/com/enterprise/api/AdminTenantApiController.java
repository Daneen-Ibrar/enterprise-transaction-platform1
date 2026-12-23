package com.enterprise.api;

import com.enterprise.tenant.Tenant;
import com.enterprise.tenant.TenantRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v2/tenants")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminTenantApiController {

    private final TenantRepository tenantRepository;

    public AdminTenantApiController(TenantRepository tenantRepository) {
        this.tenantRepository = tenantRepository;
    }

    @GetMapping
    public ResponseEntity<List<Tenant>> list() {
        return ResponseEntity.ok(tenantRepository.findAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Tenant> get(@PathVariable Long id) {
        return tenantRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<Tenant> create(@RequestBody Tenant tenant) {
        tenant.setId(null); // enforce create
        return ResponseEntity.ok(tenantRepository.save(tenant));
    }

    @PutMapping("/{id}")
    public ResponseEntity<Tenant> update(@PathVariable Long id, @RequestBody Tenant updates) {
        return tenantRepository.findById(id).map(existing -> {
            existing.setName(updates.getName());
            existing.setActive(updates.isActive());
            existing.setDescription(updates.getDescription());
            return ResponseEntity.ok(tenantRepository.save(existing));
        }).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable Long id) {
        if (!tenantRepository.existsById(id)) return ResponseEntity.notFound().build();
        tenantRepository.deleteById(id);
        return ResponseEntity.ok(Map.of("deleted", id));
    }
}