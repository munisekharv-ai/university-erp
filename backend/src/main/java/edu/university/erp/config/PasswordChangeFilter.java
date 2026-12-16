package edu.university.erp.config;

import edu.university.erp.iam.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Set;

/**
 * TKT-0001: while a token says the user still has an administrator-set password, the only API calls allowed
 * are reading their own profile and changing the password. Everything else gets 403 with a clear reason.
 */
public class PasswordChangeFilter extends OncePerRequestFilter {
    private static final Set<String> ALLOWED = Set.of("/api/auth/me", "/api/auth/change-password");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken jwt
                && Boolean.TRUE.equals(jwt.getToken().getClaimAsBoolean(TokenService.PASSWORD_CHANGE_CLAIM))
                && req.getRequestURI().startsWith("/api/")
                && !ALLOWED.contains(req.getRequestURI())) {
            res.setStatus(HttpServletResponse.SC_FORBIDDEN);
            res.setContentType("application/problem+json");
            res.getWriter().write("{\"status\":403,\"title\":\"Forbidden\",\"code\":\"PASSWORD_CHANGE_REQUIRED\","
                    + "\"detail\":\"Please change your password before continuing.\"}");
            return;
        }
        chain.doFilter(req, res);
    }
}
