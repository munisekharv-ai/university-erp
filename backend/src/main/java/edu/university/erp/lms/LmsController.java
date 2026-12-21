package edu.university.erp.lms;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/lms/offerings/{offeringId}")
public class LmsController {
    private final LmsService service;

    public LmsController(LmsService service) {
        this.service = service;
    }

    @PostMapping("/sync")
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','HOD')")
    public Map<String, Object> sync(@PathVariable Long offeringId) {
        return service.sync(offeringId);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','HOD','DEAN','FACULTY','AUDITOR')")
    public Map<String, Object> course(@PathVariable Long offeringId) {
        return service.course(offeringId);
    }
}
