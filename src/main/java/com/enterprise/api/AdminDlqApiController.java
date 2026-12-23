package com.enterprise.api;

import com.enterprise.reliability.DlqEntry;
import com.enterprise.reliability.DlqEntryRepository;
import com.enterprise.reliability.DlqProcessorService;
import com.enterprise.reliability.DlqScheduler;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v2/dlq")
@PreAuthorize("hasRole('SUPER_ADMIN')")
public class AdminDlqApiController {

    private final DlqEntryRepository dlqEntryRepository;
    private final DlqProcessorService dlqProcessorService;
    private final DlqScheduler dlqScheduler;

    public AdminDlqApiController(DlqEntryRepository dlqEntryRepository,
                                 DlqProcessorService dlqProcessorService,
                                 DlqScheduler dlqScheduler) {
        this.dlqEntryRepository = dlqEntryRepository;
        this.dlqProcessorService = dlqProcessorService;
        this.dlqScheduler = dlqScheduler;
    }

    @GetMapping
    public ResponseEntity<Page<DlqEntry>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(dlqEntryRepository.findAll(
                PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))));
    }

    @GetMapping("/{id}")
    public ResponseEntity<DlqEntry> get(@PathVariable Long id) {
        return dlqEntryRepository.findById(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<?> retry(@PathVariable Long id) {
        try {
            dlqProcessorService.retryDlq(id);
            return ResponseEntity.ok(Map.of("status", "retried", "id", id));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/process-now")
    public ResponseEntity<?> processNow() {
        dlqScheduler.processDlq();
        return ResponseEntity.ok(Map.of("status", "processing_triggered"));
    }
}