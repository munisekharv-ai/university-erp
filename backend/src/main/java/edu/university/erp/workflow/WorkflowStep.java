package edu.university.erp.workflow;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.persistence.*;

@Entity
@Table(name = "workflow_step")
public class WorkflowStep {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @JsonIgnore
    @ManyToOne(optional = false) @JoinColumn(name = "definition_id")
    private WorkflowDefinition definition;
    @Column(name = "step_order", nullable = false) private int stepOrder;
    @Column(nullable = false) private String name;
    @Column(name = "approver_role", nullable = false) private String approverRole;
    @Column(name = "sla_hours") private Integer slaHours;

    protected WorkflowStep() {}

    public WorkflowStep(WorkflowDefinition definition, int stepOrder, String name, String approverRole, Integer slaHours) {
        this.definition = definition;
        this.stepOrder = stepOrder;
        this.name = name;
        this.approverRole = approverRole;
        this.slaHours = slaHours;
    }

    public Long getId() { return id; }
    public int getStepOrder() { return stepOrder; }
    public String getName() { return name; }
    public String getApproverRole() { return approverRole; }
    public Integer getSlaHours() { return slaHours; }
}
