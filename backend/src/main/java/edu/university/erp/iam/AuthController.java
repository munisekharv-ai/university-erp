package edu.university.erp.iam;

import edu.university.erp.audit.AuditService;
import edu.university.erp.common.CurrentUser;
import edu.university.erp.common.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final AuditService audit;
    private final UserService userService;

    public AuthController(AppUserRepository users, PasswordEncoder encoder, TokenService tokens,
                          AuditService audit, UserService userService) {
        this.users = users;
        this.encoder = encoder;
        this.tokens = tokens;
        this.audit = audit;
        this.userService = userService;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@Valid @RequestBody UserRequests.Login req) {
        var user = users.findByUsername(req.username())
                .filter(AppUser::isActive)
                .filter(u -> encoder.matches(req.password(), u.getPasswordHash()));
        if (user.isEmpty()) {
            audit.recordStandalone(req.username(), "LOGIN_FAILED", "USER", null, null);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED, "Invalid username or password"));
        }
        audit.recordStandalone(req.username(), "LOGIN", "USER", user.get().getId(), null);
        return ResponseEntity.ok(Map.of(
                "accessToken", tokens.issue(user.get()),
                "tokenType", "Bearer",
                "expiresIn", tokens.ttlSeconds(),
                "user", user.get()));
    }

    @GetMapping("/me")
    public AppUser me() {
        return users.findByUsername(CurrentUser.username())
                .orElseThrow(() -> new NotFoundException("User", CurrentUser.username()));
    }

    /** Returns a fresh token, because the old one may still carry the password-change requirement. */
    @PostMapping("/change-password")
    public Map<String, Object> changePassword(@Valid @RequestBody UserRequests.ChangePassword req) {
        AppUser u = userService.changeOwnPassword(CurrentUser.username(), req.currentPassword(), req.newPassword());
        return Map.of("accessToken", tokens.issue(u), "tokenType", "Bearer", "expiresIn", tokens.ttlSeconds(), "user", u);
    }
}
