package edu.university.erp.masterdata;

import edu.university.erp.common.BaseEntity;
import edu.university.erp.common.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST endpoints for every master-data entity:
 *   GET    /api/master/{entity}?activeOnly=true
 *   GET    /api/master/{entity}/{id}
 *   POST   /api/master/{entity}            (ADMIN, REGISTRAR)
 *   PUT    /api/master/{entity}/{id}       (ADMIN, REGISTRAR)
 *   DELETE /api/master/{entity}/{id}       deactivates (ADMIN, REGISTRAR)
 * Each entity gets its own typed endpoints so request bodies are validated against the right class.
 */
public final class MasterDataController {
    private MasterDataController() {}

    abstract static class Base<T extends BaseEntity> {
        protected final MasterDataService service;
        protected final JpaRepository<T, Long> repo;
        protected final String type;

        Base(MasterDataService service, JpaRepository<T, Long> repo, String type) {
            this.service = service;
            this.repo = repo;
            this.type = type;
        }

        @GetMapping
        public List<T> list(@RequestParam(defaultValue = "false") boolean activeOnly) {
            return service.list(repo, activeOnly);
        }

        @GetMapping("/{id}")
        public T get(@PathVariable Long id) {
            return service.get(repo, id, type);
        }

        @PostMapping
        @ResponseStatus(HttpStatus.CREATED)
        @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR')")
        public T create(@Valid @RequestBody T body) {
            return service.create(repo, body, type);
        }

        @PutMapping("/{id}")
        @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR')")
        public T update(@PathVariable Long id, @Valid @RequestBody T body) {
            return service.update(repo, id, body, type);
        }

        @DeleteMapping("/{id}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        @PreAuthorize("hasAnyRole('ADMIN','REGISTRAR')")
        public void deactivate(@PathVariable Long id) {
            service.deactivate(repo, id, type);
        }
    }

    @RestController @RequestMapping("/api/master/campuses")
    public static class Campuses extends Base<Campus> {
        Campuses(MasterDataService s, CampusRepository r) { super(s, r, "CAMPUS"); }
    }

    @RestController @RequestMapping("/api/master/schools")
    public static class Schools extends Base<School> {
        Schools(MasterDataService s, SchoolRepository r) { super(s, r, "SCHOOL"); }
    }

    @RestController @RequestMapping("/api/master/departments")
    public static class Departments extends Base<Department> {
        Departments(MasterDataService s, DepartmentRepository r) { super(s, r, "DEPARTMENT"); }
    }

    @RestController @RequestMapping("/api/master/programs")
    public static class Programs extends Base<Program> {
        Programs(MasterDataService s, ProgramRepository r) { super(s, r, "PROGRAM"); }
    }

    @RestController @RequestMapping("/api/master/regulations")
    public static class Regulations extends Base<Regulation> {
        Regulations(MasterDataService s, RegulationRepository r) { super(s, r, "REGULATION"); }
    }

    @RestController @RequestMapping("/api/master/courses")
    public static class Courses extends Base<Course> {
        Courses(MasterDataService s, CourseRepository r) { super(s, r, "COURSE"); }
    }

    @RestController @RequestMapping("/api/master/academic-years")
    public static class AcademicYears extends Base<AcademicYear> {
        AcademicYears(MasterDataService s, AcademicYearRepository r) { super(s, r, "ACADEMIC_YEAR"); }

        @GetMapping("/current")
        public AcademicYear current() {
            return service.list(repo, true).stream().filter(AcademicYear::isCurrent).findFirst()
                    .orElseThrow(() -> new NotFoundException("Current academic year", "-"));
        }
    }

    /** Small summary for the dashboard. */
    @RestController @RequestMapping("/api/master/summary")
    public static class Summary {
        private final CampusRepository campuses; private final SchoolRepository schools;
        private final DepartmentRepository departments; private final ProgramRepository programs;
        private final CourseRepository courses;

        Summary(CampusRepository c, SchoolRepository s, DepartmentRepository d, ProgramRepository p, CourseRepository co) {
            campuses = c; schools = s; departments = d; programs = p; courses = co;
        }

        @GetMapping
        public Map<String, Long> summary() {
            return Map.of("campuses", campuses.count(), "schools", schools.count(),
                    "departments", departments.count(), "programs", programs.count(), "courses", courses.count());
        }
    }
}
