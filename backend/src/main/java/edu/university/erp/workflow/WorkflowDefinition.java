package edu.university.erp.workflow;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "workflow_definition")
public class WorkflowDefinition extends BaseEntity {
    @Column(nullable = false, unique = true) private String code;
    @Column(nullable = false) private String name;
    @Column(name = "entity_type", nullable = false) private String entityType;

    @OneToMany(mappedBy = "definition", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @OrderBy("stepOrder")
    private List<WorkflowStep> steps = new ArrayList<>();

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getEntityType() { return entityType; }
    public void setEntityType(String entityType) { this.entityType = entityType; }
    public List<WorkflowStep> getSteps() { return steps; }

    public WorkflowStep step(int order) {
        return steps.stream().filter(s -> s.getStepOrder() == order).findFirst().orElse(null);
    }

    public int lastStep() {
        return steps.stream().mapToInt(WorkflowStep::getStepOrder).max().orElse(0);
    }
}
