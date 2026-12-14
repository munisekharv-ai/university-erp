package edu.university.erp.masterdata;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AcademicYearRepository extends JpaRepository<AcademicYear, Long> {
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update AcademicYear y set y.current = false where y.current = true and y.id <> :keepId")
    int clearCurrentExcept(@org.springframework.data.repository.query.Param("keepId") Long keepId);
}
