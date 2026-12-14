package edu.university.erp.masterdata;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BaseEntity;
import edu.university.erp.common.NotFoundException;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Generic create / update / deactivate for master data, with audit on every change. */
@Service
public class MasterDataService {
    private final EntityManager em;
    private final AuditService audit;
    private final AcademicYearRepository academicYears;

    public MasterDataService(EntityManager em, AuditService audit, AcademicYearRepository academicYears) {
        this.em = em;
        this.audit = audit;
        this.academicYears = academicYears;
    }

    @Transactional(readOnly = true)
    public <T extends BaseEntity> List<T> list(JpaRepository<T, Long> repo, boolean activeOnly) {
        return repo.findAll(Sort.by("id")).stream().filter(e -> !activeOnly || e.isActive()).toList();
    }

    @Transactional(readOnly = true)
    public <T extends BaseEntity> T get(JpaRepository<T, Long> repo, Long id, String type) {
        return repo.findById(id).orElseThrow(() -> new NotFoundException(type, id));
    }

    @Transactional
    public <T extends BaseEntity> T create(JpaRepository<T, Long> repo, T entity, String type) {
        entity.setId(null);
        beforeSave(entity, -1L);
        T saved = repo.save(entity);
        audit.record("CREATE", type, saved.getId(), describe(saved));
        return reload(repo, saved.getId(), type);
    }

    @Transactional
    public <T extends BaseEntity> T update(JpaRepository<T, Long> repo, Long id, T entity, String type) {
        T existing = repo.findById(id).orElseThrow(() -> new NotFoundException(type, id));
        String before = describe(existing);
        entity.setId(id);
        beforeSave(entity, id);
        T saved = repo.save(entity);
        audit.record("UPDATE", type, id, "before=" + before + " after=" + describe(saved));
        return reload(repo, id, type);
    }

    /** Master data is never hard-deleted because other records refer to it. */
    @Transactional
    public <T extends BaseEntity> void deactivate(JpaRepository<T, Long> repo, Long id, String type) {
        T existing = repo.findById(id).orElseThrow(() -> new NotFoundException(type, id));
        existing.setActive(false);
        audit.record("DEACTIVATE", type, id, describe(existing));
    }

    /** Only one academic year can be current: clear the flag on the others before saving. */
    private void beforeSave(BaseEntity entity, Long keepId) {
        if (entity instanceof AcademicYear y && y.isCurrent()) {
            academicYears.clearCurrentExcept(keepId);
        }
    }

    private <T extends BaseEntity> T reload(JpaRepository<T, Long> repo, Long id, String type) {
        em.flush();
        em.clear();
        return repo.findById(id).orElseThrow(() -> new NotFoundException(type, id));
    }

    private static String describe(BaseEntity e) {
        return switch (e) {
            case Campus c -> "code=" + c.getCode() + ", name=" + c.getName();
            case School s -> "code=" + s.getCode() + ", name=" + s.getName() + ", campusId=" + idOf(s.getCampus());
            case Department d -> "code=" + d.getCode() + ", name=" + d.getName() + ", schoolId=" + idOf(d.getSchool());
            case Program p -> "code=" + p.getCode() + ", name=" + p.getName() + ", level=" + p.getLevel()
                    + ", departmentId=" + idOf(p.getDepartment());
            case Regulation r -> "code=" + r.getCode() + ", programId=" + idOf(r.getProgram()) + ", from=" + r.getEffectiveFrom();
            case Course c -> "code=" + c.getCode() + ", title=" + c.getTitle() + ", credits=" + c.getCredits();
            case AcademicYear y -> "code=" + y.getCode() + ", current=" + y.isCurrent();
            default -> "id=" + e.getId();
        } + ", active=" + e.isActive();
    }

    private static Object idOf(BaseEntity e) {
        return e == null ? null : e.getId();
    }
}
