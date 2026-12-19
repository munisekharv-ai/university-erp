package edu.university.erp.curriculum;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/curriculum")
public class CurriculumController {
    private final CurriculumService service;

    public CurriculumController(CurriculumService service) {
        this.service = service;
    }

    @GetMapping("/regulations/{id}")
    public Map<String, Object> regulation(@PathVariable Long id) {
        return service.regulation(id);
    }

    @GetMapping("/in-force")
    public Map<String, Object> inForce(@RequestParam Long programId, @RequestParam Long academicYearId) {
        return service.inForce(programId, academicYearId);
    }

    @PostMapping("/regulations/{id}/courses")
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','HOD')")
    public Map<String, Object> add(@PathVariable Long id, @Valid @RequestBody CurriculumRequests.AddCourse req) {
        return service.addCourse(id, req);
    }
}
