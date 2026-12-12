package com.aioptionstrading.security;

import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.ConflictException;
import com.aioptionstrading.common.NotFoundException;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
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
            throw new ConflictException("A principal named " + name + " already exists");
        }
        Set<Long> scope = accountIds == null ? Set.of() : accountIds;
        scope.forEach(accounts::require);
        String token = Tokens.generate();
        ApiPrincipal p;
        try {
            p = principals.saveAndFlush(new ApiPrincipal(name, Tokens.sha256(token), role, scope, clock.instant()));
        } catch (DataIntegrityViolationException e) {
            // Another request took the name between the check and the insert.
            throw new ConflictException("A principal named " + name + " already exists");
        }
        log.info("Issued API access {} as {} for accounts {}", name, role, scope);
        return new Issued(p, token);
    }

    @Transactional
    public ApiPrincipal revoke(long principalId) {
        ApiPrincipal p = principals.findById(principalId)
                .orElseThrow(() -> new NotFoundException("Principal " + principalId + " not found"));
        if (p.active() && p.getRole() == ApiRole.ADMIN && principals.countByRoleAndRevokedAtIsNull(ApiRole.ADMIN) <= 1) {
            throw new ConflictException("Issue another admin before revoking the last one");
        }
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

    /**
     * Creates an admin from the configured hash when no principal has it yet: the first admin on a
     * fresh database, or a recovery admin after the operator lost every admin token and set a new
     * hash. Only someone who can change the app's configuration can do that. A hash already on
     * file, revoked or not, creates nothing. Not one transaction on purpose: the repository commits
     * the insert, so when several instances start at once the one that loses the race sees a
     * constraint failure here and carries on.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void bootstrap() {
        String hash = properties.bootstrapAdminTokenSha256();
        if (hash == null || principals.findByTokenSha256(hash).isPresent()) {
            return;
        }
        boolean recovery = principals.existsByRoleAndRevokedAtIsNull(ApiRole.ADMIN);
        String name = principals.existsByName("bootstrap-admin") ? "bootstrap-admin-" + clock.millis() : "bootstrap-admin";
        try {
            principals.save(new ApiPrincipal(name, hash, ApiRole.ADMIN, Set.of(), clock.instant()));
            if (recovery) {
                log.warn("Created the recovery admin {} from a new configured token hash; revoke admins whose tokens are lost", name);
            } else {
                log.info("Created the bootstrap admin {} from the configured token hash", name);
            }
        } catch (DataIntegrityViolationException e) {
            if (principals.findByTokenSha256(hash).isEmpty()) {
                throw e;
            }
            log.info("Another instance created the bootstrap admin first");
        }
    }
}
