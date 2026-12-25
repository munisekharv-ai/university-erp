package edu.university.erp.campus;

import jakarta.validation.constraints.*;

import java.time.LocalDateTime;

public final class CampusRequests {
    private CampusRequests() {}

    public record NewRequest(@NotNull @Pattern(regexp = "ELECTRICAL|PLUMBING|CARPENTRY|HOUSEKEEPING|IT|HOSTEL|OTHER") String category,
                             @NotNull @Pattern(regexp = "HIGH|MEDIUM|LOW") String priority,
                             @NotBlank @Size(max = 100) String location, @NotBlank @Size(max = 1000) String description, String assetTag) {}

    public record Assign(@NotNull Long assigneeId) {}

    public record Resolve(@NotBlank @Size(max = 500) String resolution) {}

    public record Reason(@NotBlank @Size(max = 500) String reason) {}

    public record Facility(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 200) String name,
                           @NotNull @Pattern(regexp = "AUDITORIUM|SEMINAR_HALL|SPORTS|GUEST_HOUSE|OTHER") String kind, @NotNull @Min(1) Integer capacity) {}

    public record Booking(@NotNull Long facilityId, @NotBlank @Size(max = 300) String purpose, @NotNull @Min(1) Integer attendees,
                          @NotNull LocalDateTime startsAt, @NotNull LocalDateTime endsAt) {}

    public record Decision(@Size(max = 300) String note) {}
}
