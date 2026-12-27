package edu.university.erp.transport;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalTime;

public final class TransportRequests {
    private TransportRequests() {}

    public record Vehicle(@NotBlank @Size(max = 20) String regNo, @NotNull @Min(1) Integer seats, @Size(max = 100) String driver) {}

    public record Route(@NotBlank @Size(max = 20) String code, @NotBlank @Size(max = 200) String name, @NotNull @DecimalMin("1") BigDecimal feePerSemester) {}

    public record Stop(@NotNull @Min(1) Integer seq, @NotBlank @Size(max = 100) String name, @NotNull LocalTime pickupTime) {}

    public record AssignVehicle(@NotNull Long vehicleId) {}

    public record Apply(@NotNull Long routeId, @NotNull Long stopId, @NotNull Long academicYearId, @NotNull @Min(1) @Max(14) Integer semester) {}

    public record Reason(@NotBlank @Size(max = 300) String reason) {}
}
