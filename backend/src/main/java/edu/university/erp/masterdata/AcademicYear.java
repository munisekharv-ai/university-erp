package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "academic_year")
public class AcademicYear extends BaseEntity {

    @NotBlank @Size(max = 20) @Column(nullable = false, unique = true) private String code;
    @NotNull @Column(name = "start_date", nullable = false) private LocalDate startDate;
    @NotNull @Column(name = "end_date", nullable = false) private LocalDate endDate;
    @Column(name = "is_current", nullable = false) private boolean current;

    @AssertTrue(message = "end date must be after start date")
    private boolean isDateRangeValid() { return startDate == null || endDate == null || endDate.isAfter(startDate); }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }
    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }
    public boolean isCurrent() { return current; }
    public void setCurrent(boolean current) { this.current = current; }
}
