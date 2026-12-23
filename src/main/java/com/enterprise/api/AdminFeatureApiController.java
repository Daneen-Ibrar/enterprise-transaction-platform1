package com.enterprise.api;

import com.enterprise.feature.FeatureFlag;
import com.enterprise.feature.FeatureFlagService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v2/features")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MERCHANT_ADMIN')")
public class AdminFeatureApiController {

    private final FeatureFlagService featureFlagService;

    public AdminFeatureApiController(FeatureFlagService featureFlagService) {
        this.featureFlagService = featureFlagService;
    }

    @GetMapping
    public ResponseEntity<List<FeatureFlag>> list() {
        return ResponseEntity.ok(featureFlagService.findAll());
    }

    @PutMapping("/{name}")
    public ResponseEntity<?> toggle(@PathVariable String name, @RequestBody Map<String, Boolean> body) {
        Boolean enabled = body.get("enabled");
        if (enabled == null) return ResponseEntity.badRequest().body(Map.of("error", "Missing 'enabled' field"));
        
        featureFlagService.setEnabled(name, enabled);
        return ResponseEntity.ok(Map.of("flag", name, "enabled", enabled));
    }
}