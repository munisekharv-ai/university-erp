package edu.university.erp.pbas;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class PbasRequests {
    private PbasRequests() {}

    public record Cycle(@NotBlank @Size(max = 200) String title, @NotNull LocalDate periodFrom, @NotNull LocalDate periodTo) {}

    public record Teaching(@NotNull @Pattern(regexp = "SCIENCE|HUMANITIES") String discipline, @NotNull @Min(1) @Max(2000) Integer classesAssigned) {}

    public record Activity(@NotNull @Pattern(regexp = "[a-g]") String code, @NotBlank @Size(max = 300) String description, @NotBlank @Size(max = 500) String evidence) {}

    public record Research(@NotBlank @Size(max = 30) String category, @NotBlank @Size(max = 400) String title, @NotBlank @Size(max = 500) String evidence,
                           @DecimalMin("0") BigDecimal impactFactor, @Min(1) Integer authors, Boolean principalAuthor, Boolean joint, @DecimalMin("0") BigDecimal amount) {}

    public record PaperDetails(@DecimalMin("0") BigDecimal impactFactor, @NotNull @Min(1) Integer authors, boolean principalAuthor,
                               @Pattern(regexp = "PATENT_INTERNATIONAL|PATENT_NATIONAL") String patentLevel) {}

    public record Verdict(boolean accept, @Size(max = 300) String note) {}

    public record Remarks(@Size(max = 1000) String remarks) {}
}
