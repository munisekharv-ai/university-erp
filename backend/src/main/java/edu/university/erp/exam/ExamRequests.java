package edu.university.erp.exam;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** Request bodies for the M08 Examinations and Digital Evaluation API. */
public final class ExamRequests {
    private ExamRequests() {}

    public record Part(@NotBlank @Size(max = 20) String partCode, @NotNull @DecimalMin(value = "0", inclusive = false) BigDecimal maxMarks) {}

    public record CreateExam(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 200) String name,
                             @NotNull Long courseId, @NotNull Long academicYearId, String examType, LocalDate examDate,
                             @NotEmpty List<@Valid Part> parts) {}

    public record Register(@NotEmpty List<Long> studentIds) {}

    public record Scan(@NotNull Long registrationId, @NotBlank @Size(max = 60) String barcode, @NotNull @Min(1) Integer pageCount) {}

    public record Segment(@NotNull Long questionPartId, @NotNull @Min(1) Integer pageFrom, @NotNull @Min(1) Integer pageTo, String imageRef) {}

    public record Segments(@NotEmpty List<@Valid Segment> segments) {}

    public record Assign(@NotEmpty List<Long> scriptIds, @NotBlank String evaluator) {}

    public record Mark(@NotNull Long segmentId, @NotNull @DecimalMin("0") BigDecimal marks, @Size(max = 300) String remark) {}

    public record Marks(@NotEmpty List<@Valid Mark> marks) {}

    public record Reason(@Size(max = 300) String reason) {}
}
