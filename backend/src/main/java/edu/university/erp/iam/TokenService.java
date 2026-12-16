package edu.university.erp.iam;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Service
public class TokenService {
    /** True while the user still has an administrator-set password; see PasswordChangeFilter. */
    public static final String PASSWORD_CHANGE_CLAIM = "pwd_change";

    private final JwtEncoder encoder;
    private final JwtProperties props;

    public TokenService(JwtEncoder encoder, JwtProperties props) {
        this.encoder = encoder;
        this.props = props;
    }

    public String issue(AppUser user) {
        Instant now = Instant.now();
        List<String> roles = user.getRoles().stream().map(Role::getCode).sorted().toList();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer("university-erp")
                .issuedAt(now)
                .expiresAt(now.plus(props.ttlMinutes(), ChronoUnit.MINUTES))
                .subject(user.getUsername())
                .claim("name", user.getFullName())
                .claim("roles", roles)
                .claim(PASSWORD_CHANGE_CLAIM, user.isMustChangePassword())
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    public long ttlSeconds() {
        return props.ttlMinutes() * 60;
    }
}
