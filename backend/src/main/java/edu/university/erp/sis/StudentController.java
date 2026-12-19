package edu.university.erp.sis;

import edu.university.erp.common.CurrentUser;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/students")
public class StudentController {
    static final List<String> STAFF = List.of("ADMIN", "REGISTRAR", "ADMISSIONS", "HOD", "DEAN", "AUDITOR", "COE");
    private final StudentService service;

    public StudentController(StudentService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','ADMISSIONS','HOD','DEAN','AUDITOR','COE')")
    public List<Map<String, Object>> list(@RequestParam(required = false) Long programId) {
        return service.list(programId);
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return service.record(service.userIdOf(CurrentUser.username()));
    }

    @GetMapping("/{id}")
    public Map<String, Object> record(@PathVariable Long id) {
        boolean staff = CurrentUser.roles().stream().anyMatch(STAFF::contains);
        if (!staff && !id.equals(service.userIdOf(CurrentUser.username()))) throw new AccessDeniedException("not your record");
        return service.record(id);
    }
}
