package edu.university.erp.iam;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;

/** Creates the first ADMIN account on an empty database. */
@Configuration
public class AdminBootstrap {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    @Bean
    ApplicationRunner createDefaultAdmin(AppUserRepository users, RoleRepository roles, PasswordEncoder encoder,
                                         TransactionTemplate tx,
                                         @Value("${ERP_ADMIN_PASSWORD:Admin@123}") String password) {
        return args -> tx.executeWithoutResult(s -> {
            if (users.existsByUsername("admin")) return;
            AppUser admin = new AppUser();
            admin.setUsername("admin");
            admin.setPasswordHash(encoder.encode(password));
            admin.setFullName("System Administrator");
            admin.setUserType(AppUser.UserType.STAFF);
            admin.setUniqueId("EMP-0001");
            admin.setRoles(Set.of(roles.findByCode("ADMIN").orElseThrow()));
            users.save(admin);
            log.warn("Created default 'admin' user. Change its password after first login.");
        });
    }
}
