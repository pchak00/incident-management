package com.incidentplatform.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.util.List;

final class ApiOriginFilter extends OncePerRequestFilter {
    private final List<String> hosts;
    private final SecurityProblems problems;

    ApiOriginFilter(List<String> hosts, SecurityProblems problems) {
        this.hosts = hosts;
        this.problems = problems;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        if (path.isEmpty()) {
            path = request.getRequestURI().substring(request.getContextPath().length());
        }
        if (path.startsWith("/api/")) {
            String host = request.getServerName();
            String origin = request.getHeader(HttpHeaders.ORIGIN);
            if (hosts.stream().noneMatch(host::equalsIgnoreCase) || (origin != null && !sameOrigin(origin, request))) {
                problems.write(request, response, HttpStatus.FORBIDDEN, "forbidden", "Use the configured API origin.");
                return;
            }
            if (path.equals("/api/auth/login") && request.getMethod().equals("POST") && !formBody(request)) {
                problems.write(request, response, HttpStatus.BAD_REQUEST, "invalid-input",
                        "Submit email and password in a form body.");
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private static boolean formBody(HttpServletRequest request) {
        try {
            return request.getQueryString() == null && request.getContentType() != null
                    && MediaType.APPLICATION_FORM_URLENCODED.isCompatibleWith(MediaType.parseMediaType(request.getContentType()));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static boolean sameOrigin(String value, HttpServletRequest request) {
        try {
            URI origin = URI.create(value);
            int port = origin.getPort() == -1 ? ("https".equalsIgnoreCase(origin.getScheme()) ? 443 : 80) : origin.getPort();
            return request.getServerName().equalsIgnoreCase(origin.getHost())
                    && request.getScheme().equalsIgnoreCase(origin.getScheme()) && request.getServerPort() == port
                    && origin.getRawUserInfo() == null && origin.getRawQuery() == null && origin.getRawFragment() == null
                    && origin.getRawPath().isEmpty();
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
