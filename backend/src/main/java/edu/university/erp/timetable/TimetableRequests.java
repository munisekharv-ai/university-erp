package edu.university.erp.timetable;

import jakarta.validation.constraints.*;

import java.time.LocalTime;

public final class TimetableRequests {
    private TimetableRequests() {}

    public record Room(@NotBlank @Size(max = 20) String code, @NotBlank @Size(max = 100) String name, @NotNull @Min(1) Integer capacity) {}

    public record Slot(@NotNull Long offeringId, @NotNull Long facultyId, @NotNull Long roomId,
                       @NotNull @Min(1) @Max(7) Integer dayOfWeek, @NotNull LocalTime startTime, @NotNull LocalTime endTime) {}
}
