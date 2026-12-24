package edu.university.erp.library;

import jakarta.validation.constraints.*;

import java.time.LocalDate;

public final class LibraryRequests {
    private LibraryRequests() {}

    public record Title(@NotBlank @Size(max = 20) String isbn, @NotBlank @Size(max = 300) String title, @NotBlank @Size(max = 300) String authors,
                        @Size(max = 200) String publisher, @Min(1450) @Max(2100) Integer year) {}

    public record Copy(@NotBlank @Size(max = 30) String accessionNo, @Size(max = 40) String shelf) {}

    public record Issue(@NotBlank String accessionNo, @NotNull Long userId, @NotNull LocalDate issuedOn) {}

    public record Return(@NotNull LocalDate returnedOn) {}

    public record Renew(@NotNull LocalDate renewedOn) {}

    public record Lost(@NotNull LocalDate reportedOn, @NotNull @DecimalMin("1") java.math.BigDecimal replacementCost) {}

    public record Hold(@NotNull Long titleId) {}
}
