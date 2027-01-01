package edu.university.erp.alumni;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class AlumniRequests {
    private AlumniRequests() {}

    public record Convocation(@NotBlank @Size(max = 200) String title, @NotNull LocalDate ceremonyOn, @NotNull @DecimalMin("1") BigDecimal minCredits) {}

    public record Nominate(@NotNull Long programId) {}

    public record Profile(@Email @Size(max = 200) String email, @Size(max = 200) String employer, @Size(max = 100) String designation,
                          @Size(max = 100) String city, boolean listed) {}

    public record Event(@NotBlank @Size(max = 200) String title, @NotNull LocalDate heldOn, @NotBlank @Size(max = 200) String venue, @NotNull @Min(1) Integer capacity) {}
}
