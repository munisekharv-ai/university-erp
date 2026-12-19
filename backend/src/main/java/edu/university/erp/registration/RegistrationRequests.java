package edu.university.erp.registration;

import jakarta.validation.constraints.*;

public final class RegistrationRequests {
    private RegistrationRequests() {}

    public record Offering(@NotNull Long courseId, @NotNull Long academicYearId, @NotNull @Min(1) @Max(14) Integer semester,
                           @Size(max = 10) String section, @NotNull @Min(1) Integer capacity) {}

    public record Cohort(@NotNull Long programId, @NotNull Long academicYearId, @NotNull @Min(1) @Max(14) Integer semester) {}
}
