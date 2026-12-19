package com.incidentplatform.Entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import static com.google.common.base.Preconditions.checkArgument;

@Entity
@Table(name = "authentication_accounts")
public class AuthenticationAccount {
    @Id
    private Long engineerId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "engineer_id", updatable = false)
    private Engineer engineer;

    @Column(nullable = false, length = 60)
    private String passwordHash;

    @Column(nullable = false)
    private long credentialRevision;

    protected AuthenticationAccount() {}

    public AuthenticationAccount(Engineer engineer, String passwordHash) {
        checkArgument(engineer != null, "An authentication account requires an engineer.");
        this.engineer = engineer;
        this.passwordHash = requireHash(passwordHash);
    }

    public Long getEngineerId() {
        return engineerId;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public long credentialRevision() {
        return credentialRevision;
    }

    public void replacePasswordHash(String hash) {
        String validHash = requireHash(hash);
        credentialRevision = Math.incrementExact(credentialRevision);
        passwordHash = validHash;
    }

    private static String requireHash(String hash) {
        checkArgument(hash != null && hash.length() == 60 && hash.matches("\\$2[aby]\\$[0-9]{2}\\$[./A-Za-z0-9]{53}"),
                "An authentication account requires a BCrypt hash.");
        return hash;
    }
}
