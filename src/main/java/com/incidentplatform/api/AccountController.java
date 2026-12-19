package com.incidentplatform.api;

import com.incidentplatform.application.auth.AccountManagement;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/engineers/{id}/account")
class AccountController {
    private final AccountManagement accounts;

    AccountController(AccountManagement accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    ResponseEntity<Void> provision(@PathVariable @Positive long id, @Valid @RequestBody PasswordRequest body) {
        accounts.provision(id, body.password());
        return ResponseEntity.status(201).build();
    }

    @PostMapping("/reset-password")
    ResponseEntity<Void> reset(@PathVariable @Positive long id, @Valid @RequestBody PasswordRequest body) {
        accounts.resetPassword(id, body.password());
        return ResponseEntity.noContent().build();
    }

    record PasswordRequest(@NotNull String password) {
        @Override
        public String toString() {
            return "Account password request";
        }
    }
}
