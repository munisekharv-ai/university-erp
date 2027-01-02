package edu.university.erp.pbas;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/pbas")
public class PbasController {
    private static final String IQAC = "hasAnyRole('ADMIN','IQAC')";
    private static final String TEACHER = "hasAnyRole('FACULTY','HOD')";
    private final PbasService service;

    public PbasController(PbasService service) {
        this.service = service;
    }

    @GetMapping("/cycles")
    public List<Map<String, Object>> cycles() { return service.cycles(); }

    @PostMapping("/cycles") @PreAuthorize(IQAC)
    public Map<String, Object> create(@Valid @RequestBody PbasRequests.Cycle req) { return service.createCycle(req); }

    @PostMapping("/cycles/{id}/close") @PreAuthorize(IQAC)
    public Map<String, Object> close(@PathVariable Long id) { return service.closeCycle(id); }

    @GetMapping("/cycles/{id}/report") @PreAuthorize("hasAnyRole('ADMIN','IQAC','DEAN','AUDITOR')")
    public Map<String, Object> report(@PathVariable Long id) { return service.report(id); }

    @GetMapping("/cycles/{id}/queue") @PreAuthorize("hasRole('HOD')")
    public List<Map<String, Object>> queue(@PathVariable Long id) { return service.queue(id); }

    @PostMapping("/cycles/{id}/appraisals") @PreAuthorize(TEACHER)
    public Map<String, Object> start(@PathVariable Long id) { return service.start(id); }

    @GetMapping("/appraisals/mine") @PreAuthorize(TEACHER)
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/appraisals/{id}")
    public Map<String, Object> get(@PathVariable Long id) { return service.appraisal(id); }

    @PutMapping("/appraisals/{id}/teaching") @PreAuthorize(TEACHER)
    public Map<String, Object> teaching(@PathVariable Long id, @Valid @RequestBody PbasRequests.Teaching req) { return service.setTeaching(id, req); }

    @PostMapping("/appraisals/{id}/refresh") @PreAuthorize(TEACHER)
    public Map<String, Object> refresh(@PathVariable Long id) { return service.refresh(id); }

    @PostMapping("/appraisals/{id}/activities") @PreAuthorize(TEACHER)
    public Map<String, Object> activity(@PathVariable Long id, @Valid @RequestBody PbasRequests.Activity req) { return service.addActivity(id, req); }

    @PostMapping("/appraisals/{id}/research") @PreAuthorize(TEACHER)
    public Map<String, Object> research(@PathVariable Long id, @Valid @RequestBody PbasRequests.Research req) { return service.addResearch(id, req); }

    @PutMapping("/research/{itemId}") @PreAuthorize(TEACHER)
    public Map<String, Object> details(@PathVariable Long itemId, @Valid @RequestBody PbasRequests.PaperDetails req) { return service.setDetails(itemId, req); }

    @PostMapping("/appraisals/{id}/submit") @PreAuthorize(TEACHER)
    public Map<String, Object> submit(@PathVariable Long id) { return service.submit(id); }

    @PostMapping("/activities/{itemId}/verdict") @PreAuthorize("hasRole('HOD')")
    public Map<String, Object> activityVerdict(@PathVariable Long itemId, @Valid @RequestBody PbasRequests.Verdict req) { return service.verdict("pbas_activity", itemId, req); }

    @PostMapping("/research/{itemId}/verdict") @PreAuthorize("hasRole('HOD')")
    public Map<String, Object> researchVerdict(@PathVariable Long itemId, @Valid @RequestBody PbasRequests.Verdict req) { return service.verdict("pbas_research_item", itemId, req); }

    @PostMapping("/appraisals/{id}/return") @PreAuthorize("hasRole('HOD')")
    public Map<String, Object> sendBack(@PathVariable Long id, @Valid @RequestBody PbasRequests.Remarks req) { return service.sendBack(id, req.remarks()); }

    @PostMapping("/appraisals/{id}/finalise") @PreAuthorize("hasRole('HOD')")
    public Map<String, Object> finalise(@PathVariable Long id, @Valid @RequestBody PbasRequests.Remarks req) { return service.finalise(id, req.remarks()); }
}
