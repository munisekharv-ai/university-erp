package edu.university.erp.iam;

import edu.university.erp.common.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class UserAdminController {
    private final AppUserRepository users;
    private final RoleRepository roles;
    private final UserService service;

    public UserAdminController(AppUserRepository users, RoleRepository roles, UserService service) {
        this.users = users;
        this.roles = roles;
        this.service = service;
    }

    @GetMapping("/users")
    public List<AppUser> list() {
        return users.findAll(Sort.by("username"));
    }

    @GetMapping("/users/{id}")
    public AppUser get(@PathVariable Long id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    public AppUser create(@Valid @RequestBody UserRequests.Create req) {
        return service.create(req);
    }

    @PutMapping("/users/{id}")
    public AppUser update(@PathVariable Long id, @Valid @RequestBody UserRequests.Update req) {
        return service.update(id, req);
    }

    @PostMapping("/users/{id}/reset-password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resetPassword(@PathVariable Long id, @Valid @RequestBody UserRequests.ResetPassword req) {
        service.resetPassword(id, req.newPassword());
    }

    @GetMapping("/roles")
    @PreAuthorize("isAuthenticated()")
    public List<Role> roles() {
        return roles.findAll(Sort.by("code"));
    }
}
