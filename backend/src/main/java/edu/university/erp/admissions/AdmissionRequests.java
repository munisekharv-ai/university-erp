package edu.university.erp.admissions;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class AdmissionRequests {
    private AdmissionRequests() {}

    public record Apply(@NotBlank @Size(max = 200) String fullName, @NotBlank @Email @Size(max = 200) String email,
                        LocalDate dateOfBirth, @NotNull Long programId, @NotNull Long academicYearId,
                        @DecimalMin("0") @DecimalMax("100") BigDecimal qualifyingScore) {}

    public record Decision(@NotBlank @Size(max = 300) String reason) {}
}
