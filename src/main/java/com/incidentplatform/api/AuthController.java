package com.incidentplatform.api;

import com.incidentplatform.application.EngineerManagement;
import com.incidentplatform.application.auth.AccountManagement;
import com.incidentplatform.application.incident.IncidentAuthorization;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
class AuthController {
    private final AccountManagement accounts;
    private final EngineerManagement engineers;
    private final IncidentAuthorization authorization;

    AuthController(AccountManagement accounts, EngineerManagement engineers, IncidentAuthorization authorization) {
        this.accounts = accounts;
        this.engineers = engineers;
        this.authorization = authorization;
    }

    @GetMapping("/csrf")
    Token csrf(CsrfToken token) {
        return new Token(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/me")
    EngineerController.Response me() {
        return EngineerController.Response.from(engineers.get(authorization.requireCallerId()));
    }

    @PostMapping("/change-password")
    ResponseEntity<Void> change(@Valid @RequestBody PasswordChange body, Authentication actor,
                                HttpServletRequest request, HttpServletResponse response) {
        accounts.changePassword(body.currentPassword(), body.newPassword());
        new SecurityContextLogoutHandler().logout(request, response, actor);
        return ResponseEntity.noContent().build();
    }

    record Token(String headerName, String token) {
        @Override
        public String toString() {
            return "CSRF token";
        }
    }

    record PasswordChange(@NotNull String currentPassword, @NotNull String newPassword) {
        @Override
        public String toString() {
            return "Password change request";
        }
    }
}
