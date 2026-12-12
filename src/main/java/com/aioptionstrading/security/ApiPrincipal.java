package com.aioptionstrading.security;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * A caller of the API: a person or a service, with one role and the accounts it may reach. Only a
 * SHA-256 hash of its token is stored; the token itself is shown once when issued.
 */
@Entity
@Table(name = "api_principals")
public class ApiPrincipal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 80)
    private String name;

    @Column(name = "token_sha256", nullable = false, unique = true, length = 64)
    private String tokenSha256;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ApiRole role;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "api_principal_accounts", joinColumns = @JoinColumn(name = "principal_id"))
    @Column(name = "account_id", nullable = false)
    private Set<Long> accountIds = new HashSet<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected ApiPrincipal() {
    }

    public ApiPrincipal(String name, String tokenSha256, ApiRole role, Set<Long> accountIds, Instant now) {
        this.name = Objects.requireNonNull(name, "name");
        this.tokenSha256 = Objects.requireNonNull(tokenSha256, "tokenSha256");
        this.role = Objects.requireNonNull(role, "role");
        this.accountIds = new HashSet<>(accountIds == null ? Set.of() : accountIds);
        this.createdAt = Objects.requireNonNull(now, "now");
        if (!tokenSha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("tokenSha256 must be 64 lower-case hex characters");
        }
    }

    public boolean active() {
        return revokedAt == null;
    }

    /** True when this caller may reach the account at all. */
    public boolean canReach(long accountId) {
        return active() && (role == ApiRole.ADMIN || accountIds.contains(accountId));
    }

    void revoke(Instant now) {
        if (revokedAt == null) {
            revokedAt = now;
        }
    }

    void grant(long accountId) {
        accountIds.add(accountId);
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public ApiRole getRole() {
        return role;
    }

    public Set<Long> getAccountIds() {
        return Set.copyOf(accountIds);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getRevokedAt() {
        return revokedAt;
    }

    @Override
    public String toString() {
        return "ApiPrincipal[" + id + ", " + name + ", " + role + "]";
    }
}
