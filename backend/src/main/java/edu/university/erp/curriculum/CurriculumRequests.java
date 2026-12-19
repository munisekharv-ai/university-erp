package edu.university.erp.curriculum;

import jakarta.validation.constraints.*;

public final class CurriculumRequests {
    private CurriculumRequests() {}

    public record AddCourse(@NotNull @Min(1) @Max(14) Integer semester, @NotNull Long courseId,
                            @Pattern(regexp = "CORE|ELECTIVE") String category) {}
}
