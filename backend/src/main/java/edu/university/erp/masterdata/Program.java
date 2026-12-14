package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "program")
public class Program extends BaseEntity {

    public enum Level { DIPLOMA, UG, PG, PHD, CERTIFICATE }

    @NotBlank @Size(max = 20) @Column(nullable = false, unique = true) private String code;
    @NotBlank @Size(max = 200) @Column(nullable = false) private String name;
    @NotNull @Enumerated(EnumType.STRING) @Column(nullable = false) private Level level;
    @NotNull @Min(1) @Max(7) @Column(name = "duration_years", nullable = false) private Integer durationYears;
    @Min(0) @Column(name = "total_credits") private Integer totalCredits;
    @NotNull @ManyToOne(fetch = FetchType.EAGER, optional = false) @JoinColumn(name = "department_id") private Department department;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Level getLevel() { return level; }
    public void setLevel(Level level) { this.level = level; }
    public Integer getDurationYears() { return durationYears; }
    public void setDurationYears(Integer durationYears) { this.durationYears = durationYears; }
    public Integer getTotalCredits() { return totalCredits; }
    public void setTotalCredits(Integer totalCredits) { this.totalCredits = totalCredits; }
    public Department getDepartment() { return department; }
    public void setDepartment(Department department) { this.department = department; }
}
