package edu.university.erp.support;

import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

public final class SupportRequests {
    private SupportRequests() {}

    public record NewGrievance(@NotNull @Pattern(regexp = "ACADEMIC|EXAMINATION|FEES|HOSTEL|HARASSMENT|OTHER") String category,
                               @NotBlank @Size(max = 200) String subject, @NotBlank @Size(max = 4000) String details, Long invoiceId) {}

    public record Text(@NotBlank @Size(max = 2000) String text) {}

    public record Slot(@NotNull LocalDateTime startsAt, @NotNull @Min(15) @Max(120) Integer minutes, @NotNull @Pattern(regexp = "IN_PERSON|ONLINE") String mode) {}

    public record Book(@NotNull Long slotId, @Size(max = 500) String concern) {}

    public record Complete(@NotNull @Pattern(regexp = "COMPLETED|NO_SHOW") String outcome, @Size(max = 4000) String note) {}
}
