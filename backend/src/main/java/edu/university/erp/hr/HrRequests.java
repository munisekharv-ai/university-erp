package edu.university.erp.hr;

import jakarta.validation.constraints.*;

import java.time.LocalDate;

public final class HrRequests {
    private HrRequests() {}

    public record Create(@NotNull Long userId, @NotBlank @Size(max = 30) String employeeNo, @NotNull Long departmentId,
                         @NotBlank @Size(max = 100) String designation,
                         @NotNull @Pattern(regexp = "PERMANENT|CONTRACT|VISITING") String employmentType, @NotNull LocalDate joinedOn) {}

    public record Exit(@NotNull LocalDate exitedOn, @NotBlank @Size(max = 300) String reason) {}

    public record Status(@NotNull @Pattern(regexp = "ACTIVE|ON_LEAVE") String status) {}
}
