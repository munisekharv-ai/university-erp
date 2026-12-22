package edu.university.erp.finance;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;

public final class FinanceRequests {
    private FinanceRequests() {}

    public record StructureItem(@NotNull Long programId, @NotNull Long academicYearId, @NotNull @Min(1) @Max(14) Integer semester,
                                @NotBlank @Size(max = 40) String component, @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal amount) {}

    public record Generate(@NotNull Long programId, @NotNull Long academicYearId, @NotNull @Min(1) @Max(14) Integer semester) {}

    public record Payment(@NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal amount,
                          @NotNull @Pattern(regexp = "CASH|BANK_TRANSFER|CARD|UPI|DD") String mode, @NotBlank @Size(max = 60) String reference) {}

    public record Concession(@NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal amount, @NotBlank @Size(max = 300) String reason) {}
}
