package edu.university.erp.attendance;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/attendance")
public class AttendanceController {
    private final AttendanceService service;

    public AttendanceController(AttendanceService service) {
        this.service = service;
    }

    @PostMapping("/slots/{slotId}")
    @PreAuthorize("hasAnyRole('ADMIN','FACULTY')")
    public Map<String, Object> take(@PathVariable Long slotId, @Valid @RequestBody AttendanceRequests.Take req) {
        return service.take(slotId, req);
    }

    @GetMapping("/offerings/{offeringId}")
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','HOD','DEAN','FACULTY','AUDITOR')")
    public Map<String, Object> summary(@PathVariable Long offeringId) {
        return service.summary(offeringId);
    }

    @GetMapping("/me")
    public List<Map<String, Object>> mine() {
        return service.mine();
    }

    @GetMapping("/mentees")
    @PreAuthorize("hasRole('FACULTY')")
    public List<Map<String, Object>> mentees() {
        return service.mentees();
    }

    @PostMapping("/mentors")
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','HOD')")
    public Map<String, Object> assign(@Valid @RequestBody AttendanceRequests.Mentor req) {
        return service.assignMentor(req);
    }
}
