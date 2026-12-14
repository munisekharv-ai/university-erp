package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "course")
public class Course extends BaseEntity {

    public enum CourseType { THEORY, LAB, PROJECT, ELECTIVE, AUDIT }

    @NotBlank @Size(max = 20) @Column(nullable = false, unique = true) private String code;
    @NotBlank @Size(max = 200) @Column(nullable = false) private String title;
    @NotNull @DecimalMin("0") @Column(nullable = false, precision = 4, scale = 1) private BigDecimal credits;
    @NotNull @Enumerated(EnumType.STRING) @Column(name = "course_type", nullable = false) private CourseType courseType = CourseType.THEORY;
    @NotNull @ManyToOne(fetch = FetchType.EAGER, optional = false) @JoinColumn(name = "department_id") private Department department;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public BigDecimal getCredits() { return credits; }
    public void setCredits(BigDecimal credits) { this.credits = credits; }
    public CourseType getCourseType() { return courseType; }
    public void setCourseType(CourseType courseType) { this.courseType = courseType; }
    public Department getDepartment() { return department; }
    public void setDepartment(Department department) { this.department = department; }
}
