package edu.university.erp.research;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/research")
public class ResearchController {
    private static final String OFFICE = "hasAnyRole('ADMIN','RESEARCH')";
    private static final String FACULTY = "hasAnyRole('FACULTY','HOD')";
    private static final String READ = "hasAnyRole('ADMIN','RESEARCH','DEAN','IQAC','AUDITOR')";
    private final ResearchService service;

    public ResearchController(ResearchService service) {
        this.service = service;
    }

    @GetMapping("/projects")
    public List<Map<String, Object>> projects(@RequestParam(required = false) String status) { return service.projects(status); }

    @GetMapping("/projects/{id}")
    public Map<String, Object> project(@PathVariable Long id) { return service.project(id); }

    @PostMapping("/projects") @PreAuthorize(FACULTY)
    public Map<String, Object> create(@Valid @RequestBody ResearchRequests.Project req) { return service.create(req); }

    @PutMapping("/projects/{id}") @PreAuthorize(FACULTY)
    public Map<String, Object> revise(@PathVariable Long id, @Valid @RequestBody ResearchRequests.Project req) { return service.revise(id, req); }

    @PostMapping("/projects/{id}/submit") @PreAuthorize(FACULTY)
    public Map<String, Object> submit(@PathVariable Long id) { return service.submit(id); }

    @PostMapping("/projects/{id}/review") @PreAuthorize(OFFICE)
    public Map<String, Object> review(@PathVariable Long id, @Valid @RequestBody ResearchRequests.Review req) { return service.review(id, req); }

    @PostMapping("/projects/{id}/close") @PreAuthorize(OFFICE)
    public Map<String, Object> close(@PathVariable Long id, @Valid @RequestBody ResearchRequests.Note req) { return service.close(id, req.comments()); }

    @PostMapping("/projects/{id}/expenses") @PreAuthorize(FACULTY)
    public Map<String, Object> expense(@PathVariable Long id, @Valid @RequestBody ResearchRequests.Expense req) { return service.addExpense(id, req); }

    @GetMapping("/outputs")
    public List<Map<String, Object>> outputs(@RequestParam(required = false) String status) { return service.outputs(status); }

    @PostMapping("/outputs") @PreAuthorize(FACULTY)
    public Map<String, Object> output(@Valid @RequestBody ResearchRequests.Output req) { return service.addOutput(req); }

    @PostMapping("/outputs/{id}/verify") @PreAuthorize(OFFICE)
    public Map<String, Object> verify(@PathVariable Long id, @Valid @RequestBody ResearchRequests.Verify req) { return service.verify(id, req); }

    @GetMapping("/report") @PreAuthorize(READ)
    public Map<String, Object> report() { return service.report(); }
}
