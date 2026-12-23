package edu.university.erp.procurement;

import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/procurement")
public class ProcurementController {
    private static final String STORES = "hasAnyRole('ADMIN','STORES')";
    private static final String READ = "hasAnyRole('ADMIN','STORES','HOD','DEAN','FINANCE','AUDITOR')";
    private static final String REQUESTERS = "hasAnyRole('ADMIN','STORES','HOD','DEAN','FACULTY','REGISTRAR')";
    private final ProcurementService service;

    public ProcurementController(ProcurementService service) {
        this.service = service;
    }

    @GetMapping("/vendors") @PreAuthorize(READ)
    public List<Map<String, Object>> vendors() { return service.vendors(); }

    @PostMapping("/vendors") @PreAuthorize(STORES)
    public Map<String, Object> vendor(@Valid @RequestBody ProcurementRequests.Vendor req) { return service.createVendor(req); }

    @GetMapping("/items") @PreAuthorize(REQUESTERS + " or hasRole('FINANCE') or hasRole('AUDITOR')")
    public List<Map<String, Object>> items() { return service.items(); }

    @PostMapping("/items") @PreAuthorize(STORES)
    public Map<String, Object> item(@Valid @RequestBody ProcurementRequests.Item req) { return service.createItem(req); }

    @GetMapping("/items/{id}/movements") @PreAuthorize(READ)
    public List<Map<String, Object>> movements(@PathVariable Long id) { return service.movements(id); }

    @PostMapping("/items/{id}/issue") @PreAuthorize(STORES)
    public Map<String, Object> issue(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.Issue req) { return service.issue(id, req); }

    @GetMapping("/requests") @PreAuthorize(REQUESTERS + " or hasRole('FINANCE') or hasRole('AUDITOR')")
    public List<Map<String, Object>> requests(@RequestParam(required = false) String status) { return service.requests(status); }

    @GetMapping("/requests/{id}") @PreAuthorize(REQUESTERS + " or hasRole('FINANCE') or hasRole('AUDITOR')")
    public Map<String, Object> request(@PathVariable Long id) { return service.request(id); }

    @PostMapping("/requests") @PreAuthorize(REQUESTERS)
    public Map<String, Object> raise(@Valid @RequestBody ProcurementRequests.NewRequest req) { return service.raise(req); }

    @PostMapping("/requests/{id}/approve") @PreAuthorize("hasAnyRole('ADMIN','HOD')")
    public Map<String, Object> approve(@PathVariable Long id, @Valid @RequestBody(required = false) ProcurementRequests.Decision req) {
        return service.decide(id, true, req == null ? null : req.note());
    }

    @PostMapping("/requests/{id}/reject") @PreAuthorize("hasAnyRole('ADMIN','HOD')")
    public Map<String, Object> reject(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.Note req) { return service.decide(id, false, req.note()); }

    @GetMapping("/orders") @PreAuthorize(READ)
    public List<Map<String, Object>> orders() { return service.orders(); }

    @GetMapping("/orders/{id}") @PreAuthorize(READ)
    public Map<String, Object> order(@PathVariable Long id) { return service.order(id); }

    @PostMapping("/orders") @PreAuthorize(STORES)
    public Map<String, Object> placeOrder(@Valid @RequestBody ProcurementRequests.NewOrder req) { return service.placeOrder(req); }

    @PostMapping("/orders/{id}/receipts") @PreAuthorize(STORES)
    public Map<String, Object> receive(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.NewReceipt req) { return service.receive(id, req); }

    @GetMapping("/assets") @PreAuthorize(READ)
    public List<Map<String, Object>> assets(@RequestParam(required = false) Long departmentId, @RequestParam(required = false) String status) {
        return service.assets(departmentId, status);
    }

    @GetMapping("/assets/mine")
    public List<Map<String, Object>> myAssets() { return service.myAssets(); }

    @GetMapping("/assets/{id}") @PreAuthorize(READ)
    public Map<String, Object> asset(@PathVariable Long id) { return service.asset(id); }

    @PostMapping("/assets/{id}/transfer") @PreAuthorize(STORES)
    public Map<String, Object> transfer(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.Transfer req) { return service.transfer(id, req); }

    @PostMapping("/assets/{id}/repair") @PreAuthorize(STORES)
    public Map<String, Object> repair(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.Note req) { return service.repair(id, true, req.note()); }

    @PostMapping("/assets/{id}/return") @PreAuthorize(STORES)
    public Map<String, Object> returned(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.Note req) { return service.repair(id, false, req.note()); }

    @PostMapping("/assets/{id}/dispose") @PreAuthorize(STORES)
    public Map<String, Object> dispose(@PathVariable Long id, @Valid @RequestBody ProcurementRequests.Dispose req) { return service.dispose(id, req); }
}
