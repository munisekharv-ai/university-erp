package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "department")
public class Department extends BaseEntity {

    @NotBlank @Size(max = 20) @Column(nullable = false, unique = true) private String code;
    @NotBlank @Size(max = 200) @Column(nullable = false) private String name;
    @NotNull @ManyToOne(fetch = FetchType.EAGER, optional = false) @JoinColumn(name = "school_id") private School school;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }
}
