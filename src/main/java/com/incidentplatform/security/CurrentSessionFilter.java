package com.incidentplatform.security;

import com.incidentplatform.Repository.AuthenticationAccountRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

final class CurrentSessionFilter extends OncePerRequestFilter {
    private final AuthenticationAccountRepository accounts;
    private final SecurityProblems problems;
    private final RequestMatcher dashboard;

    CurrentSessionFilter(AuthenticationAccountRepository accounts, SecurityProblems problems, RequestMatcher dashboard) {
        this.accounts = accounts;
        this.problems = problems;
        this.dashboard = dashboard;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        // A revoked session can still download the shell and recover through the sign-in flow.
        return dashboard.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AccountPrincipal principal) {
            List<AuthenticationAccountRepository.SessionRole> roles;
            try {
                roles = accounts.findSessionRoles(principal.engineerId());
            } catch (DataAccessException ex) {
                problems.write(request, response, HttpStatus.INTERNAL_SERVER_ERROR, "internal-error",
                        "An unexpected server error occurred.");
                return;
            }
            if (roles.isEmpty() || roles.getFirst().getRevision() != principal.revision()) {
                var session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                SecurityContextHolder.clearContext();
                problems.write(request, response, HttpStatus.UNAUTHORIZED, "unauthenticated",
                        "An authenticated engineer is required.");
                return;
            }

            var authorities = roles.stream().map(AuthenticationAccountRepository.SessionRole::getRole)
                    .filter(Objects::nonNull)
                    .map(role -> new SimpleGrantedAuthority("ROLE_" + role.name()))
                    .toList();
            // The session context can be shared by simultaneous requests. Replace only this request's context.
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
            SecurityContextHolder.setContext(context);
        }
        chain.doFilter(request, response);
    }
}
