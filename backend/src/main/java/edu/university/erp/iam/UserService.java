package edu.university.erp.iam;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.BusinessException;
import edu.university.erp.common.NotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
public class UserService {
    private final AppUserRepository users;
    private final RoleRepository roles;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public UserService(AppUserRepository users, RoleRepository roles, PasswordEncoder encoder, AuditService audit) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.audit = audit;
    }

    @Transactional
    public AppUser create(UserRequests.Create req) {
        if (users.existsByUsername(req.username())) {
            throw new BusinessException("Username " + req.username() + " is already taken");
        }
        AppUser u = new AppUser();
        u.setUsername(req.username());
        u.setPasswordHash(encoder.encode(req.password()));
        u.setMustChangePassword(req.mustChangePassword() == null || req.mustChangePassword());
        apply(u, req.fullName(), req.email(), req.userType(), req.uniqueId(), req.departmentId(), req.roles());
        AppUser saved = users.save(u);
        audit.record("CREATE", "USER", saved.getId(), "username=" + saved.getUsername() + ", roles=" + req.roles());
        return saved;
    }

    @Transactional
    public AppUser update(Long id, UserRequests.Update req) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        String beforeRoles = u.getRoles().stream().map(Role::getCode).sorted().toList().toString();
        apply(u, req.fullName(), req.email(), req.userType(), req.uniqueId(), req.departmentId(), req.roles());
        if (req.active() != null) u.setActive(req.active());
        audit.record("UPDATE", "USER", id, "username=" + u.getUsername() + ", roles " + beforeRoles + " -> " + req.roles()
                + ", active=" + u.isActive());
        return u;
    }

    @Transactional
    public void resetPassword(Long id, String newPassword) {
        AppUser u = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        u.setPasswordHash(encoder.encode(newPassword));
        u.setMustChangePassword(true);
        audit.record("RESET_PASSWORD", "USER", id, "username=" + u.getUsername());
    }

    @Transactional
    public AppUser changeOwnPassword(String username, String current, String newPassword) {
        AppUser u = users.findByUsername(username).orElseThrow(() -> new NotFoundException("User", username));
        if (!encoder.matches(current, u.getPasswordHash())) {
            throw new BusinessException("Current password is incorrect");
        }
        if (encoder.matches(newPassword, u.getPasswordHash())) {
            throw new BusinessException("Choose a new password that is different from the current one");
        }
        u.setPasswordHash(encoder.encode(newPassword));
        boolean wasForced = u.isMustChangePassword();
        u.setMustChangePassword(false);
        audit.record("CHANGE_PASSWORD", "USER", u.getId(), wasForced ? "self-service (required change completed)" : "self-service");
        return u;
    }

    private void apply(AppUser u, String fullName, String email, AppUser.UserType type, String uniqueId,
                       Long departmentId, Set<String> roleCodes) {
        u.setFullName(fullName);
        u.setEmail(email == null || email.isBlank() ? null : email);
        u.setUserType(type);
        u.setUniqueId(uniqueId == null || uniqueId.isBlank() ? null : uniqueId);
        u.setDepartmentId(departmentId);
        List<Role> found = roles.findByCodeIn(roleCodes);
        if (found.size() != roleCodes.size()) {
            throw new BusinessException("Unknown role in " + roleCodes);
        }
        u.setRoles(new HashSet<>(found));
    }
}
