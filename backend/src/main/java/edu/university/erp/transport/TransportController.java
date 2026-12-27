package edu.university.erp.transport;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/transport")
public class TransportController {
    private static final String DESK = "hasAnyRole('ADMIN','TRANSPORT')";
    private final TransportService service;

    public TransportController(TransportService service) {
        this.service = service;
    }

    @GetMapping("/vehicles") @PreAuthorize(DESK)
    public List<Map<String, Object>> vehicles() { return service.vehicles(); }

    @PostMapping("/vehicles") @PreAuthorize(DESK)
    public Map<String, Object> vehicle(@Valid @RequestBody TransportRequests.Vehicle req) { return service.addVehicle(req); }

    @GetMapping("/routes")
    public List<Map<String, Object>> routes() { return service.routes(); }

    @GetMapping("/routes/{id}")
    public Map<String, Object> route(@PathVariable Long id) { return service.route(id); }

    @PostMapping("/routes") @PreAuthorize(DESK)
    public Map<String, Object> addRoute(@Valid @RequestBody TransportRequests.Route req) { return service.addRoute(req); }

    @PostMapping("/routes/{id}/stops") @PreAuthorize(DESK)
    public Map<String, Object> addStop(@PathVariable Long id, @Valid @RequestBody TransportRequests.Stop req) { return service.addStop(id, req); }

    @PostMapping("/routes/{id}/vehicle") @PreAuthorize(DESK)
    public Map<String, Object> assign(@PathVariable Long id, @Valid @RequestBody TransportRequests.AssignVehicle req) { return service.assignVehicle(id, req.vehicleId()); }

    @PostMapping("/passes") @PreAuthorize("hasRole('STUDENT')")
    public Map<String, Object> apply(@Valid @RequestBody TransportRequests.Apply req) { return service.apply(req); }

    @GetMapping("/passes/mine") @PreAuthorize("hasRole('STUDENT')")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/passes") @PreAuthorize(DESK + " or hasRole('FINANCE') or hasRole('AUDITOR')")
    public List<Map<String, Object>> passes(@RequestParam(required = false) Long routeId, @RequestParam(required = false) String status) {
        return service.passes(routeId, status);
    }

    @GetMapping("/passes/{id}")
    public Map<String, Object> pass(@PathVariable Long id) { return service.pass(id); }

    @PostMapping("/passes/{id}/approve") @PreAuthorize(DESK)
    public Map<String, Object> approve(@PathVariable Long id) { return service.approve(id); }

    @PostMapping("/passes/{id}/reject") @PreAuthorize(DESK)
    public Map<String, Object> reject(@PathVariable Long id, @Valid @RequestBody TransportRequests.Reason req) { return service.reject(id, req.reason()); }

    @PostMapping("/passes/{id}/cancel")
    public Map<String, Object> cancel(@PathVariable Long id, @Valid @RequestBody TransportRequests.Reason req) { return service.cancel(id, req.reason()); }

    @GetMapping("/passes/check/{passNo}") @PreAuthorize(DESK)
    public Map<String, Object> check(@PathVariable String passNo) { return service.check(passNo); }
}
