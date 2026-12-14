package edu.university.erp.workflow;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "approval_action")
public class ApprovalAction {
    public enum Type { SUBMIT, APPROVE, REJECT, CANCEL, COMMENT }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "request_id", nullable = false) private Long requestId;
    @Column(name = "step_order") private Integer stepOrder;
    @Enumerated(EnumType.STRING) @Column(nullable = false) private Type action;
    @Column(nullable = false) private String actor;
    private String comment;
    @Column(name = "acted_at", nullable = false) private OffsetDateTime actedAt = OffsetDateTime.now();

    protected ApprovalAction() {}

    public ApprovalAction(Long requestId, Integer stepOrder, Type action, String actor, String comment) {
        this.requestId = requestId;
        this.stepOrder = stepOrder;
        this.action = action;
        this.actor = actor;
        this.comment = comment;
    }

    public Long getId() { return id; }
    public Long getRequestId() { return requestId; }
    public Integer getStepOrder() { return stepOrder; }
    public Type getAction() { return action; }
    public String getActor() { return actor; }
    public String getComment() { return comment; }
    public OffsetDateTime getActedAt() { return actedAt; }
}
