package edu.university.erp.exam;

import edu.university.erp.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/exams")
public class ExamController {
    private static final String COE = "hasAnyRole('ADMIN','COE')";
    private final ExamService service;

    public ExamController(ExamService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN','COE','REGISTRAR','AUDITOR','HOD','DEAN')")
    public List<Map<String, Object>> list() { return service.exams(); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(COE)
    public Map<String, Object> create(@Valid @RequestBody ExamRequests.CreateExam req) { return service.createExam(req); }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN','COE','REGISTRAR','AUDITOR','HOD','DEAN')")
    public Map<String, Object> get(@PathVariable Long id) { return service.exam(id); }

    @GetMapping("/{id}/registrations")
    @PreAuthorize("hasAnyRole('ADMIN','COE','REGISTRAR','AUDITOR','HOD','DEAN')")
    public List<Map<String, Object>> registrations(@PathVariable Long id) { return service.registrations(id); }

    @PostMapping("/{id}/registrations")
    @PreAuthorize(COE)
    public List<Map<String, Object>> register(@PathVariable Long id, @Valid @RequestBody ExamRequests.Register req) {
        return service.register(id, req.studentIds());
    }

    @PostMapping("/{id}/scripts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(COE)
    public Map<String, Object> scan(@PathVariable Long id, @Valid @RequestBody ExamRequests.Scan req) { return service.scan(id, req); }

    @GetMapping("/{id}/releases")
    @PreAuthorize("hasAnyRole('ADMIN','COE','REGISTRAR','AUDITOR')")
    public List<Map<String, Object>> releases(@PathVariable Long id) { return service.releases(id); }

    @PostMapping("/{id}/release")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(COE)
    public Map<String, Object> release(@PathVariable Long id, @Valid @RequestBody(required = false) ExamRequests.Reason r) {
        return service.release(id, CurrentUser.username(), r == null ? null : r.reason());
    }

    @GetMapping("/people/students")
    @PreAuthorize(COE)
    public List<Map<String, Object>> students() { return service.people("STUDENT"); }

    @GetMapping("/people/evaluators")
    @PreAuthorize(COE)
    public List<Map<String, Object>> evaluators() { return service.people("EVALUATOR"); }

    // ---- answer scripts

    @GetMapping("/scripts/mine")
    @PreAuthorize("hasRole('EVALUATOR')")
    public List<Map<String, Object>> myScripts() { return service.scriptsForEvaluator(CurrentUser.username()); }

    @GetMapping("/scripts/{scriptId}")
    @PreAuthorize("hasAnyRole('ADMIN','COE','EVALUATOR','AUDITOR')")
    public Map<String, Object> script(@PathVariable Long scriptId) {
        Map<String, Object> s = service.script(scriptId);
        if (!CurrentUser.roles().contains("ADMIN") && !CurrentUser.roles().contains("COE") && !CurrentUser.roles().contains("AUDITOR")
                && !CurrentUser.username().equals(s.get("evaluator")))
            throw new org.springframework.security.access.AccessDeniedException("not assigned");
        return s;
    }

    @PutMapping("/scripts/{scriptId}/segments")
    @PreAuthorize(COE)
    public Map<String, Object> segment(@PathVariable Long scriptId, @Valid @RequestBody ExamRequests.Segments req) {
        return service.segment(scriptId, req.segments());
    }

    @PostMapping("/scripts/assign")
    @PreAuthorize(COE)
    public List<Map<String, Object>> assign(@Valid @RequestBody ExamRequests.Assign req) {
        return service.assign(req.scriptIds(), req.evaluator());
    }

    @PutMapping("/scripts/{scriptId}/marks")
    @PreAuthorize("hasRole('EVALUATOR')")
    public Map<String, Object> marks(@PathVariable Long scriptId, @Valid @RequestBody ExamRequests.Marks req) {
        return service.enterMarks(scriptId, req.marks(), CurrentUser.username());
    }

    @PostMapping("/scripts/{scriptId}/approve")
    @PreAuthorize(COE)
    public Map<String, Object> approve(@PathVariable Long scriptId, @Valid @RequestBody(required = false) ExamRequests.Reason r) {
        return service.approve(scriptId, CurrentUser.username(), r == null ? null : r.reason());
    }

    @PostMapping("/scripts/{scriptId}/reopen")
    @PreAuthorize(COE)
    public Map<String, Object> reopen(@PathVariable Long scriptId, @Valid @RequestBody ExamRequests.Reason r) {
        return service.reopen(scriptId, r.reason());
    }
}
