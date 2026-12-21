package edu.university.erp.attendance;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.util.List;

public final class AttendanceRequests {
    private AttendanceRequests() {}

    public record Entry(@NotNull Long studentId, @NotNull @Pattern(regexp = "PRESENT|ABSENT|LATE|EXCUSED") String status) {}

    public record Take(@NotNull LocalDate date, @NotEmpty List<@Valid Entry> entries) {}

    public record Mentor(@NotNull Long studentId, @NotNull Long mentorId) {}
}
