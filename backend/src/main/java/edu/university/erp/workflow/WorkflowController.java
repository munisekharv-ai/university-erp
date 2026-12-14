package edu.university.erp.workflow;

import edu.university.erp.common.CurrentUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/workflow")
public class WorkflowController {
    private final WorkflowService service;

    public WorkflowController(WorkflowService service) {
        this.service = service;
    }

    @GetMapping("/definitions")
    public List<WorkflowDefinition> definitions() {
        return service.definitions();
    }

    @PostMapping("/definitions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public WorkflowDefinition createDefinition(@Valid @RequestBody WorkflowRequests.Definition req) {
        return service.createDefinition(req);
    }

    @PostMapping("/requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ApprovalRequest submit(@Valid @RequestBody WorkflowRequests.Submit req) {
        return service.submit(req, CurrentUser.username());
    }

    @GetMapping("/requests/inbox")
    public List<ApprovalRequest> inbox() {
        return service.inbox(CurrentUser.roles());
    }

    @GetMapping("/requests/mine")
    public List<ApprovalRequest> mine() {
        return service.mine(CurrentUser.username());
    }

    @GetMapping("/requests/{id}")
    public ApprovalRequest get(@PathVariable Long id) {
        return service.get(id);
    }

    @GetMapping("/requests/{id}/history")
    public List<ApprovalAction> history(@PathVariable Long id) {
        return service.history(id);
    }

    @PostMapping("/requests/{id}/approve")
    public ApprovalRequest approve(@PathVariable Long id, @Valid @RequestBody(required = false) WorkflowRequests.Decision d) {
        return service.approve(id, CurrentUser.username(), CurrentUser.roles(), d == null ? null : d.comment());
    }

    @PostMapping("/requests/{id}/reject")
    public ApprovalRequest reject(@PathVariable Long id, @Valid @RequestBody WorkflowRequests.Decision d) {
        return service.reject(id, CurrentUser.username(), CurrentUser.roles(), d.comment());
    }

    @PostMapping("/requests/{id}/cancel")
    public ApprovalRequest cancel(@PathVariable Long id, @Valid @RequestBody(required = false) WorkflowRequests.Decision d) {
        return service.cancel(id, CurrentUser.username(), d == null ? null : d.comment());
    }
}
