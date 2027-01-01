package edu.university.erp.alumni;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class AlumniController {
    private static final String REGISTRAR = "hasAnyRole('ADMIN','REGISTRAR')";
    private static final String OFFICE = "hasAnyRole('ADMIN','ALUMNI_OFFICE')";
    private final AlumniService service;

    public AlumniController(AlumniService service) {
        this.service = service;
    }

    // ---- convocation

    @GetMapping("/convocation/convocations") @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','COE','DEAN','IQAC','AUDITOR')")
    public List<Map<String, Object>> convocations() { return service.convocations(); }

    @PostMapping("/convocation/convocations") @PreAuthorize(REGISTRAR)
    public Map<String, Object> create(@Valid @RequestBody AlumniRequests.Convocation req) { return service.createConvocation(req); }

    @GetMapping("/convocation/convocations/{id}") @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR','COE','DEAN','IQAC','AUDITOR')")
    public Map<String, Object> convocation(@PathVariable Long id) { return service.convocation(id); }

    @PostMapping("/convocation/convocations/{id}/nominate") @PreAuthorize(REGISTRAR)
    public Map<String, Object> nominate(@PathVariable Long id, @Valid @RequestBody AlumniRequests.Nominate req) { return service.nominate(id, req.programId()); }

    @PostMapping("/convocation/convocations/{id}/check") @PreAuthorize(REGISTRAR)
    public Map<String, Object> check(@PathVariable Long id) { return service.check(id); }

    @PostMapping("/convocation/convocations/{id}/confer") @PreAuthorize(REGISTRAR)
    public Map<String, Object> confer(@PathVariable Long id) { return service.confer(id); }

    @GetMapping("/convocation/me") @PreAuthorize("hasRole('STUDENT')")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/convocation/verify/{certificateNo}")
    public Map<String, Object> verify(@PathVariable String certificateNo) { return service.verify(certificateNo); }

    // ---- alumni

    @GetMapping("/alumni/me") @PreAuthorize("hasRole('ALUMNI')")
    public Map<String, Object> me() { return service.myProfile(); }

    @PutMapping("/alumni/me") @PreAuthorize("hasRole('ALUMNI')")
    public Map<String, Object> update(@Valid @RequestBody AlumniRequests.Profile req) { return service.updateProfile(req); }

    @GetMapping("/alumni/directory") @PreAuthorize("hasAnyRole('ADMIN','ALUMNI_OFFICE','ALUMNI')")
    public List<Map<String, Object>> directory(@RequestParam(required = false) String q) { return service.directory(q); }

    @GetMapping("/alumni/events")
    public List<Map<String, Object>> events() { return service.events(); }

    @PostMapping("/alumni/events") @PreAuthorize(OFFICE)
    public Map<String, Object> event(@Valid @RequestBody AlumniRequests.Event req) { return service.addEvent(req); }

    @PostMapping("/alumni/events/{id}/cancel") @PreAuthorize(OFFICE)
    public Map<String, Object> cancel(@PathVariable Long id) { return service.cancelEvent(id); }

    @PostMapping("/alumni/events/{id}/rsvp") @PreAuthorize("hasRole('ALUMNI')")
    public Map<String, Object> rsvp(@PathVariable Long id) { return service.rsvp(id); }

    @GetMapping("/alumni/report") @PreAuthorize("hasAnyRole('ADMIN','ALUMNI_OFFICE','IQAC','DEAN','AUDITOR')")
    public Map<String, Object> report() { return service.report(); }
}
