package edu.university.erp.workflow;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.NotFoundException;
import edu.university.erp.iam.RoleRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Generic multi-step approval engine. Any module submits a record (entityType + entityId) against a
 * workflow definition; each step names the role that must approve. Modules react to the final outcome by
 * listening for {@link ApprovalCompletedEvent}.
 */
@Service
public class WorkflowService {
    private final WorkflowDefinitionRepository definitions;
    private final ApprovalRequestRepository requests;
    private final ApprovalActionRepository actions;
    private final RoleRepository roles;
    private final AuditService audit;
    private final ApplicationEventPublisher events;

    public WorkflowService(WorkflowDefinitionRepository definitions, ApprovalRequestRepository requests,
                           ApprovalActionRepository actions, RoleRepository roles, AuditService audit,
                           ApplicationEventPublisher events) {
        this.definitions = definitions;
        this.requests = requests;
        this.actions = actions;
        this.roles = roles;
        this.audit = audit;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public List<WorkflowDefinition> definitions() {
        return definitions.findAll();
    }

    @Transactional
    public WorkflowDefinition createDefinition(WorkflowRequests.Definition req) {
        if (definitions.findByCode(req.code()).isPresent()) {
            throw new BusinessException("Workflow " + req.code() + " already exists");
        }
        Set<String> roleCodes = new HashSet<>();
        req.steps().forEach(s -> roleCodes.add(s.approverRole()));
        if (roles.findByCodeIn(roleCodes).size() != roleCodes.size()) {
            throw new BusinessException("Unknown approver role in " + roleCodes);
        }
        WorkflowDefinition d = new WorkflowDefinition();
        d.setCode(req.code());
        d.setName(req.name());
        d.setEntityType(req.entityType());
        for (int i = 0; i < req.steps().size(); i++) {
            var s = req.steps().get(i);
            d.getSteps().add(new WorkflowStep(d, i + 1, s.name(), s.approverRole(), s.slaHours()));
        }
        WorkflowDefinition saved = definitions.save(d);
        audit.record("CREATE", "WORKFLOW_DEFINITION", saved.getId(), "code=" + saved.getCode() + ", steps=" + req.steps().size());
        return saved;
    }

    @Transactional
    public ApprovalRequest submit(WorkflowRequests.Submit req, String actor) {
        WorkflowDefinition d = definitions.findByCode(req.workflowCode())
                .filter(WorkflowDefinition::isActive)
                .orElseThrow(() -> new NotFoundException("Workflow", req.workflowCode()));
        if (d.getSteps().isEmpty()) throw new BusinessException("Workflow " + d.getCode() + " has no steps");
        if (requests.existsByEntityTypeAndEntityIdAndStatus(d.getEntityType(), req.entityId(), ApprovalRequest.Status.PENDING)) {
            throw new BusinessException("There is already a pending approval for " + d.getEntityType() + " " + req.entityId());
        }
        ApprovalRequest r = new ApprovalRequest(d, req.entityId(), req.title(), actor);
        r.moveTo(1);
        r = requests.save(r);
        actions.save(new ApprovalAction(r.getId(), null, ApprovalAction.Type.SUBMIT, actor, req.comment()));
        audit.record("SUBMIT", "APPROVAL_REQUEST", r.getId(), d.getCode() + " for " + d.getEntityType() + " " + req.entityId());
        return r;
    }

    @Transactional
    public ApprovalRequest approve(Long id, String actor, Set<String> actorRoles, String comment) {
        ApprovalRequest r = pendingFor(id, actorRoles);
        int step = r.getCurrentStep();
        actions.save(new ApprovalAction(id, step, ApprovalAction.Type.APPROVE, actor, comment));
        if (step >= r.definition().lastStep()) {
            r.close(ApprovalRequest.Status.APPROVED);
            audit.record("APPROVE_FINAL", "APPROVAL_REQUEST", id, "step " + step);
            events.publishEvent(new ApprovalCompletedEvent(r.getId(), r.getEntityType(), r.getEntityId(), r.getStatus()));
        } else {
            r.moveTo(step + 1);
            audit.record("APPROVE_STEP", "APPROVAL_REQUEST", id, "step " + step + " -> " + (step + 1));
        }
        return r;
    }

    @Transactional
    public ApprovalRequest reject(Long id, String actor, Set<String> actorRoles, String comment) {
        if (comment == null || comment.isBlank()) throw new BusinessException("A reason is required to reject");
        ApprovalRequest r = pendingFor(id, actorRoles);
        actions.save(new ApprovalAction(id, r.getCurrentStep(), ApprovalAction.Type.REJECT, actor, comment));
        audit.record("REJECT", "APPROVAL_REQUEST", id, "step " + r.getCurrentStep() + ": " + comment);
        r.close(ApprovalRequest.Status.REJECTED);
        events.publishEvent(new ApprovalCompletedEvent(r.getId(), r.getEntityType(), r.getEntityId(), r.getStatus()));
        return r;
    }

    @Transactional
    public ApprovalRequest cancel(Long id, String actor, String comment) {
        ApprovalRequest r = requests.findById(id).orElseThrow(() -> new NotFoundException("Approval request", id));
        if (r.getStatus() != ApprovalRequest.Status.PENDING) throw new BusinessException("Only pending requests can be cancelled");
        if (!r.getRequestedBy().equals(actor)) throw new BusinessException("Only the requester can cancel this request");
        actions.save(new ApprovalAction(id, r.getCurrentStep(), ApprovalAction.Type.CANCEL, actor, comment));
        r.close(ApprovalRequest.Status.CANCELLED);
        audit.record("CANCEL", "APPROVAL_REQUEST", id, comment);
        return r;
    }

    @Transactional(readOnly = true)
    public List<ApprovalRequest> inbox(Set<String> actorRoles) {
        return actorRoles.isEmpty() ? List.of() : requests.inbox(actorRoles);
    }

    @Transactional(readOnly = true)
    public List<ApprovalRequest> mine(String actor) {
        return requests.findByRequestedByOrderByCreatedAtDesc(actor);
    }

    @Transactional(readOnly = true)
    public ApprovalRequest get(Long id) {
        return requests.findById(id).orElseThrow(() -> new NotFoundException("Approval request", id));
    }

    @Transactional(readOnly = true)
    public List<ApprovalAction> history(Long id) {
        get(id);
        return actions.findByRequestIdOrderByActedAtAscIdAsc(id);
    }

    private ApprovalRequest pendingFor(Long id, Set<String> actorRoles) {
        ApprovalRequest r = requests.findById(id).orElseThrow(() -> new NotFoundException("Approval request", id));
        if (r.getStatus() != ApprovalRequest.Status.PENDING) {
            throw new BusinessException("Request is already " + r.getStatus());
        }
        String needed = r.getPendingRole();
        if (needed == null || !actorRoles.contains(needed)) {
            throw new BusinessException("Step " + r.getCurrentStep() + " must be approved by role " + needed);
        }
        return r;
    }
}
