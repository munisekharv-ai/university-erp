package edu.university.erp.accreditation;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class AccreditationRequests {
    private AccreditationRequests() {}

    public record Cycle(@NotNull @Pattern(regexp = "NAAC|NBA|NIRF") String framework, @NotBlank @Size(max = 200) String title, @NotNull Long academicYearId,
                        Long departmentId, @NotNull LocalDate periodFrom, @NotNull LocalDate periodTo) {}

    public record Metric(@NotBlank @Size(max = 20) String code, @NotBlank @Size(max = 300) String title,
                         @NotNull @Pattern(regexp = "MANUAL|PASS_PERCENTAGE|PLACEMENT_PERCENTAGE|INTERNSHIPS_COMPLETED|RESEARCH_GRANTS|VERIFIED_PUBLICATIONS|OUTREACH_ACTIVITIES") String source,
                         @Size(max = 20) String unit, @NotNull Long ownerId) {}

    public record Value(@NotNull @DecimalMin("0") BigDecimal value, @Size(max = 1000) String note) {}

    public record Evidence(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 500) String reference) {}

    public record Review(boolean approve, @Size(max = 1000) String comment) {}
}
