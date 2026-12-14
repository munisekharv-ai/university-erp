package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "regulation")
public class Regulation extends BaseEntity {

    @NotBlank @Size(max = 20) @Column(nullable = false, unique = true) private String code;
    @NotBlank @Size(max = 200) @Column(nullable = false) private String name;
    @NotNull @ManyToOne(fetch = FetchType.EAGER, optional = false) @JoinColumn(name = "program_id") private Program program;
    @NotNull @Column(name = "effective_from", nullable = false) private LocalDate effectiveFrom;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public Program getProgram() { return program; }
    public void setProgram(Program program) { this.program = program; }
    public LocalDate getEffectiveFrom() { return effectiveFrom; }
    public void setEffectiveFrom(LocalDate effectiveFrom) { this.effectiveFrom = effectiveFrom; }
}
