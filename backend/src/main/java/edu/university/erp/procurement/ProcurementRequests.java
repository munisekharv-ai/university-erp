package edu.university.erp.procurement;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ProcurementRequests {
    private ProcurementRequests() {}

    public record Vendor(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 200) String name, @Size(max = 20) String gstin) {}

    public record Item(@NotBlank @Size(max = 30) String code, @NotBlank @Size(max = 200) String name, @NotBlank @Size(max = 20) String unit,
                       @NotNull @Pattern(regexp = "CONSUMABLE|ASSET") String kind) {}

    public record RequestLine(@NotNull Long itemId, @NotNull @Min(1) Integer quantity, @NotNull @DecimalMin("0") BigDecimal estimatedUnitCost) {}

    public record NewRequest(@NotBlank @Size(max = 300) String purpose, @NotEmpty List<@Valid RequestLine> lines) {}

    public record Decision(@Size(max = 300) String note) {}

    public record OrderLine(@NotNull Long itemId, @NotNull @Min(1) Integer quantity, @NotNull @DecimalMin("0") BigDecimal unitPrice) {}

    public record NewOrder(@NotNull Long requestId, @NotNull Long vendorId, @NotEmpty List<@Valid OrderLine> lines) {}

    public record ReceiptLine(@NotNull Long itemId, @NotNull @Min(1) Integer quantity) {}

    public record NewReceipt(@NotNull LocalDate receivedOn, @NotEmpty List<@Valid ReceiptLine> lines) {}

    public record Issue(@NotNull Long departmentId, @NotNull @Min(1) Integer quantity, @NotBlank @Size(max = 300) String note) {}

    public record Transfer(@NotNull Long departmentId, Long custodianId, @Size(max = 100) String location) {}

    public record Note(@NotBlank @Size(max = 300) String note) {}

    public record Dispose(@NotNull LocalDate disposedOn, @NotBlank @Size(max = 300) String reason) {}
}
