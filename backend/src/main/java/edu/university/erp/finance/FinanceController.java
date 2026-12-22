package edu.university.erp.finance;

import edu.university.erp.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/finance")
public class FinanceController {
    private static final String FIN = "hasAnyRole('ADMIN','FINANCE')";
    private static final String READ = "hasAnyRole('ADMIN','FINANCE','REGISTRAR','AUDITOR')";
    private final FinanceService service;

    public FinanceController(FinanceService service) {
        this.service = service;
    }

    @GetMapping("/structure")
    @PreAuthorize(READ)
    public List<Map<String, Object>> structure(@RequestParam Long programId, @RequestParam Long academicYearId, @RequestParam Integer semester) {
        return service.structure(programId, academicYearId, semester);
    }

    @PostMapping("/structure")
    @PreAuthorize(FIN)
    public List<Map<String, Object>> addItem(@Valid @RequestBody FinanceRequests.StructureItem req) { return service.addStructureItem(req); }

    @PostMapping("/invoices/generate")
    @PreAuthorize(FIN)
    public Map<String, Object> generate(@Valid @RequestBody FinanceRequests.Generate req) { return service.generate(req); }

    @GetMapping("/invoices")
    @PreAuthorize(READ)
    public List<Map<String, Object>> invoices(@RequestParam(required = false) Long programId, @RequestParam(required = false) Long academicYearId,
                                              @RequestParam(required = false) String status) {
        return service.invoices(programId, academicYearId, status);
    }

    @GetMapping("/invoices/me")
    public List<Map<String, Object>> mine() { return service.mine(); }

    @GetMapping("/invoices/{id}")
    public Map<String, Object> invoice(@PathVariable Long id) {
        boolean staff = CurrentUser.roles().stream().anyMatch(List.of("ADMIN", "FINANCE", "REGISTRAR", "AUDITOR")::contains);
        if (!staff && !service.studentIdOfInvoice(id).equals(service.userIdOf(CurrentUser.username())))
            throw new AccessDeniedException("not your invoice");
        return service.invoice(id);
    }

    @PostMapping("/invoices/{id}/payments")
    @PreAuthorize(FIN)
    public Map<String, Object> pay(@PathVariable Long id, @Valid @RequestBody FinanceRequests.Payment req) { return service.pay(id, req); }

    @PostMapping("/invoices/{id}/concessions")
    @PreAuthorize(FIN)
    public Map<String, Object> concede(@PathVariable Long id, @Valid @RequestBody FinanceRequests.Concession req) { return service.concede(id, req); }
}
