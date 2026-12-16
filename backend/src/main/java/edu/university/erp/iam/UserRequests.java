package edu.university.erp.iam;

import jakarta.validation.constraints.*;

import java.util.Set;

public final class UserRequests {
    private UserRequests() {}

    public record Create(
            @NotBlank @Size(min = 3, max = 60) @Pattern(regexp = "[A-Za-z0-9._-]+") String username,
            @NotBlank @Size(min = 8, max = 100) String password,
            @NotBlank @Size(max = 200) String fullName,
            @Email String email,
            @NotNull AppUser.UserType userType,
            @Size(max = 40) String uniqueId,
            Long departmentId,
            @NotEmpty Set<String> roles,
            Boolean mustChangePassword) {}  // default true: the user must replace the password an admin chose

    public record Update(
            @NotBlank @Size(max = 200) String fullName,
            @Email String email,
            @NotNull AppUser.UserType userType,
            @Size(max = 40) String uniqueId,
            Long departmentId,
            @NotEmpty Set<String> roles,
            Boolean active) {}

    public record ResetPassword(@NotBlank @Size(min = 8, max = 100) String newPassword) {}

    public record ChangePassword(@NotBlank String currentPassword,
                                 @NotBlank @Size(min = 8, max = 100) String newPassword) {}

    public record Login(@NotBlank String username, @NotBlank String password) {}
}
