package com.aioptionstrading.security;

import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.NotFoundException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Issues, looks up and revokes API tokens. */
@Service
public class ApiAccessService {

    private static final Logger log = LoggerFactory.getLogger(ApiAccessService.class);

    private final ApiPrincipalRepository principals;
    private final AccountService accounts;
    private final SecurityProperties properties;
    private final Clock clock;

    public ApiAccessService(ApiPrincipalRepository principals, AccountService accounts, SecurityProperties properties,
            Clock clock) {
        this.principals = principals;
        this.accounts = accounts;
        this.properties = properties;
        this.clock = clock;
    }

    /** A principal and its token, which is shown this once and never stored. */
    public record Issued(ApiPrincipal principal, String token) {
        @Override
        public String toString() {
            return "Issued[" + principal + "]";
        }
    }

    @Transactional
    public Issued issue(String name, ApiRole role, Set<Long> accountIds) {
        if (name == null || !name.matches("[A-Za-z0-9._-]{1,80}")) {
            throw new IllegalArgumentException("name must be 1 to 80 letters, digits, dots, dashes or underscores");
        }
        if (principals.existsByName(name)) {
            throw new IllegalArgumentException("A principal named " + name + " already exists");
        }
        Set<Long> scope = accountIds == null ? Set.of() : accountIds;
        scope.forEach(accounts::require);
        String token = Tokens.generate();
        ApiPrincipal p = principals.save(new ApiPrincipal(name, Tokens.sha256(token), role, scope, clock.instant()));
        log.info("Issued API access {} as {} for accounts {}", name, role, scope);
        return new Issued(p, token);
    }

    @Transactional
    public ApiPrincipal revoke(long principalId) {
        ApiPrincipal p = principals.findById(principalId)
                .orElseThrow(() -> new NotFoundException("Principal " + principalId + " not found"));
        p.revoke(clock.instant());
        log.info("Revoked API access {}", p.getName());
        return p;
    }

    /** Gives a principal access to an account it does not reach yet, such as one it just opened. */
    @Transactional
    public void grant(long principalId, long accountId) {
        accounts.require(accountId);
        principals.findById(principalId).ifPresent(p -> p.grant(accountId));
    }

    @Transactional(readOnly = true)
    public Optional<ApiPrincipal> authenticate(String token) {
        if (token == null || token.isBlank() || token.length() > 200) {
            return Optional.empty();
        }
        return principals.findByTokenSha256(Tokens.sha256(token)).filter(ApiPrincipal::active);
    }

    @Transactional(readOnly = true)
    public List<ApiPrincipal> all() {
        return principals.findAll();
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void bootstrap() {
        String hash = properties.bootstrapAdminTokenSha256();
        if (hash == null || principals.existsByRoleAndRevokedAtIsNull(ApiRole.ADMIN)
                || principals.findByTokenSha256(hash).isPresent()) {
            return;
        }
        String name = principals.existsByName("bootstrap-admin") ? "bootstrap-admin-" + clock.millis() : "bootstrap-admin";
        principals.save(new ApiPrincipal(name, hash, ApiRole.ADMIN, Set.of(), clock.instant()));
        log.info("Created the bootstrap admin {} from the configured token hash", name);
    }
}
