package com.incidentplatform.security;

import com.fasterxml.jackson.annotation.JsonIgnore;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

final class AccountPrincipal implements UserDetails, CredentialsContainer {
    private final long engineerId;
    private final long revision;
    private final String email;
    private transient String hash;

    AccountPrincipal(long engineerId, long revision, String email, String hash) {
        this.engineerId = engineerId;
        this.revision = revision;
        this.email = email;
        this.hash = hash;
    }

    long engineerId() {
        return engineerId;
    }

    long revision() {
        return revision;
    }

    @Override
    public String getUsername() {
        return email;
    }

    @JsonIgnore
    @Override
    public String getPassword() {
        return hash;
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of();
    }

    @Override
    public void eraseCredentials() {
        hash = null;
    }
}
