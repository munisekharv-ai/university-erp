package edu.university.erp.workflow;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "approval_request")
public class ApprovalRequest {
    public enum Status { PENDING, APPROVED, REJECTED, CANCELLED }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.EAGER) @JoinColumn(name = "definition_id")
    private WorkflowDefinition definition;
    @Column(name = "entity_type", nullable = false) private String entityType;
    @Column(name = "entity_id", nullable = false) private String entityId;
    @Column(nullable = false) private String title;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Status status;
    @Column(name = "current_step") private Integer currentStep;
    @Column(name = "requested_by", nullable = false) private String requestedBy;
    @Column(name = "step_due_at") private OffsetDateTime stepDueAt;
    @Column(name = "created_at", nullable = false, updatable = false) private OffsetDateTime createdAt;
    @Column(name = "updated_at", nullable = false) private OffsetDateTime updatedAt;

    @PrePersist void onCreate() { createdAt = updatedAt = OffsetDateTime.now(); }
    @PreUpdate void onUpdate() { updatedAt = OffsetDateTime.now(); }

    protected ApprovalRequest() {}

    public ApprovalRequest(WorkflowDefinition definition, String entityId, String title, String requestedBy) {
        this.definition = definition;
        this.entityType = definition.getEntityType();
        this.entityId = entityId;
        this.title = title;
        this.requestedBy = requestedBy;
        this.status = Status.PENDING;
    }

    /** The role that must act now, or null when the request is closed. */
    public String getPendingRole() {
        if (status != Status.PENDING || currentStep == null) return null;
        WorkflowStep s = definition.step(currentStep);
        return s == null ? null : s.getApproverRole();
    }

    public String getPendingStepName() {
        if (status != Status.PENDING || currentStep == null) return null;
        WorkflowStep s = definition.step(currentStep);
        return s == null ? null : s.getName();
    }

    public boolean isOverdue() {
        return status == Status.PENDING && stepDueAt != null && stepDueAt.isBefore(OffsetDateTime.now());
    }

    void moveTo(Integer step) {
        this.currentStep = step;
        WorkflowStep s = step == null ? null : definition.step(step);
        this.stepDueAt = s != null && s.getSlaHours() != null ? OffsetDateTime.now().plusHours(s.getSlaHours()) : null;
    }

    void close(Status status) {
        this.status = status;
        this.currentStep = null;
        this.stepDueAt = null;
    }

    public Long getId() { return id; }
    public String getDefinitionCode() { return definition.getCode(); }
    public String getDefinitionName() { return definition.getName(); }
    public int getTotalSteps() { return definition.lastStep(); }
    WorkflowDefinition definition() { return definition; }
    public String getEntityType() { return entityType; }
    public String getEntityId() { return entityId; }
    public String getTitle() { return title; }
    public Status getStatus() { return status; }
    public Integer getCurrentStep() { return currentStep; }
    public String getRequestedBy() { return requestedBy; }
    public OffsetDateTime getStepDueAt() { return stepDueAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }
}
