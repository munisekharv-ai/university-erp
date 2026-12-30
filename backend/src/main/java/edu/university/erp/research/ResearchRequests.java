package edu.university.erp.research;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class ResearchRequests {
    private ResearchRequests() {}

    static final String HEADS = "EQUIPMENT|CONSUMABLES|TRAVEL|MANPOWER|CONTINGENCY|OVERHEAD";

    public record Head(@NotNull @Pattern(regexp = HEADS) String head, @NotNull @DecimalMin("0") BigDecimal amount) {}

    public record Member(@NotNull Long userId, @NotNull @Pattern(regexp = "CO_PI|SCHOLAR") String role) {}

    public record Project(@NotBlank @Size(max = 300) String title, @Size(max = 4000) String abstractText, @NotBlank @Size(max = 200) String fundingAgency,
                          @NotNull LocalDate startsOn, @NotNull LocalDate endsOn, @NotEmpty List<@Valid Head> budget, List<@Valid Member> members) {}

    public record Review(@NotNull @Pattern(regexp = "REVISION|APPROVED|REJECTED") String decision, @Size(max = 2000) String comments, List<@Valid Head> sanctioned) {}

    public record Note(@Size(max = 2000) String comments) {}

    public record Expense(@NotNull @Pattern(regexp = HEADS) String head, @NotNull @DecimalMin(value = "0.01") BigDecimal amount, @NotNull LocalDate spentOn,
                          @NotBlank @Size(max = 300) String description) {}

    public record Output(@NotNull @Pattern(regexp = "JOURNAL|CONFERENCE|BOOK_CHAPTER|PATENT") String kind, @NotBlank @Size(max = 400) String title,
                         @NotBlank @Size(max = 300) String venue, @NotNull @Min(1950) @Max(2100) Integer year, @Size(max = 100) String identifier,
                         @Pattern(regexp = "SCOPUS|WOS|UGC_CARE|NONE") String indexing, Long projectId) {}

    public record Verify(boolean accept, @Size(max = 500) String note) {}
}
