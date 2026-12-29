package edu.university.erp.placement;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class PlacementRequests {
    private PlacementRequests() {}

    public record Company(@NotBlank @Size(max = 200) String name, @Size(max = 100) String sector, @Size(max = 200) String website) {}

    public record Drive(@NotNull Long companyId, @NotNull @Pattern(regexp = "PLACEMENT|INTERNSHIP") String kind, @NotBlank @Size(max = 200) String roleTitle,
                        @NotNull @DecimalMin("0") BigDecimal packageAmount, @Size(max = 100) String location,
                        @NotNull @Min(1) @Max(14) Integer minSemester, @DecimalMin("0") @DecimalMax("10") BigDecimal minCgpa, @Min(0) Integer maxBacklogs,
                        @NotNull LocalDate applyBy, boolean dream, @NotEmpty List<Long> programIds, @NotEmpty List<@NotBlank @Size(max = 100) String> rounds) {}

    public record Note(@Size(max = 300) String note) {}

    public record Internship(@NotBlank @Size(max = 200) String organisation, @NotBlank @Size(max = 200) String title, @NotNull LocalDate startsOn,
                             @NotNull LocalDate endsOn, @NotNull Long mentorId, Long applicationId) {}

    public record Complete(@NotNull @Pattern(regexp = "O|A\\+|A|B\\+|B|C|P|F") String grade, @Size(max = 1000) String remarks) {}
}
