package edu.university.erp.outreach;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class OutreachRequests {
    private OutreachRequests() {}

    public record Activity(@NotBlank @Size(max = 200) String title, @NotNull @Pattern(regexp = "NSS|NCC|EXTENSION|COMMUNITY|AWARENESS") String kind,
                           @NotBlank @Size(max = 200) String partner, @NotBlank @Size(max = 200) String location, @NotNull LocalDate heldOn) {}

    public record Decision(@NotNull Boolean approve, @Size(max = 1000) String note) {}

    public record Participant(@NotNull Long studentId, @NotNull @DecimalMin(value = "0.5") @DecimalMax("24") BigDecimal hours) {}

    public record Participants(@NotEmpty List<@Valid Participant> participants) {}

    public record Evidence(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 500) String reference) {}

    public record Report(@NotBlank @Size(max = 2000) String report) {}
}
