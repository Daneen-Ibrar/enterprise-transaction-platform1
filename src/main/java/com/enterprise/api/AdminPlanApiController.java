package com.enterprise.api;

import com.enterprise.plan.PlatformPlan;
import com.enterprise.plan.PlatformPlanRepository;
import com.enterprise.subscription.SubscriptionChargeService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v2/plans")
@PreAuthorize("hasAnyRole('SUPER_ADMIN', 'MERCHANT_ADMIN')")
public class AdminPlanApiController {

    private final PlatformPlanRepository planRepository;
    private final SubscriptionChargeService chargeService;

    public AdminPlanApiController(PlatformPlanRepository planRepository,
                                  SubscriptionChargeService chargeService) {
        this.planRepository = planRepository;
        this.chargeService = chargeService;
    }

    @GetMapping
    public ResponseEntity<List<PlatformPlan>> list() {
        return ResponseEntity.ok(planRepository.findAll());
    }

    @GetMapping("/{id}")
    public ResponseEntity<PlatformPlan> get(@PathVariable Long id) {
        return planRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/assign")
    public ResponseEntity<?> assignPlan(@RequestBody Map<String, Object> body) {
        Long tenantId = Long.valueOf(body.get("tenantId").toString());
        String planCode = body.get("planCode").toString();
        Long actorId = body.containsKey("actorId") ? Long.valueOf(body.get("actorId").toString()) : 0L;
        
        chargeService.changePlan(tenantId, planCode, actorId);
        return ResponseEntity.ok(Map.of("status", "plan_changed", "tenantId", tenantId, "planCode", planCode));
    }
}