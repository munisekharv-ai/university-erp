package edu.university.erp.timetable;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/timetable")
public class TimetableController {
    private static final String MANAGE = "hasAnyRole('ADMIN','REGISTRAR','HOD')";
    private static final String READ = "hasAnyRole('ADMIN','REGISTRAR','HOD','DEAN','FACULTY','AUDITOR')";
    private final TimetableService service;

    public TimetableController(TimetableService service) {
        this.service = service;
    }

    @GetMapping("/rooms")
    @PreAuthorize(READ)
    public List<Map<String, Object>> rooms() { return service.rooms(); }

    @PostMapping("/rooms")
    @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR')")
    public Map<String, Object> room(@Valid @RequestBody TimetableRequests.Room req) { return service.createRoom(req); }

    @GetMapping("/faculty")
    @PreAuthorize(READ)
    public List<Map<String, Object>> faculty() { return service.faculty(); }

    @GetMapping("/slots")
    @PreAuthorize(READ)
    public List<Map<String, Object>> slots(@RequestParam(required = false) Long offeringId, @RequestParam(required = false) Long facultyId) {
        return service.slots(offeringId, facultyId);
    }

    @PostMapping("/slots")
    @PreAuthorize(MANAGE)
    public Map<String, Object> schedule(@Valid @RequestBody TimetableRequests.Slot req) { return service.schedule(req); }

    @DeleteMapping("/slots/{id}")
    @PreAuthorize(MANAGE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long id) { service.remove(id); }

    @GetMapping("/me")
    public List<Map<String, Object>> mine() { return service.mine(); }
}
