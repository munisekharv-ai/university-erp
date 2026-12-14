package edu.university.erp.workflow;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

public final class WorkflowRequests {
    private WorkflowRequests() {}

    public record StepSpec(@NotBlank String name, @NotBlank String approverRole, @Positive Integer slaHours) {}

    public record Definition(@NotBlank @Size(max = 60) @Pattern(regexp = "[A-Z0-9_]+") String code,
                             @NotBlank String name,
                             @NotBlank String entityType,
                             @NotEmpty List<@Valid StepSpec> steps) {}

    public record Submit(@NotBlank String workflowCode, @NotBlank String entityId, @NotBlank @Size(max = 300) String title,
                         @Size(max = 1000) String comment) {}

    public record Decision(@Size(max = 1000) String comment) {}
}
