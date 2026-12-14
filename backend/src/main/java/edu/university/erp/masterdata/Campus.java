package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;

@Entity
@Table(name = "campus")
public class Campus extends BaseEntity {

    @NotBlank @Size(max = 20) @Column(nullable = false, unique = true) private String code;
    @NotBlank @Size(max = 200) @Column(nullable = false) private String name;
    @Size(max = 500) private String address;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
}
