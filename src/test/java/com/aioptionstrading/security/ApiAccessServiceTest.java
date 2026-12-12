package com.aioptionstrading.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.common.ConflictException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class ApiAccessServiceTest {

    static final String HASH = "a".repeat(64);
    final ApiPrincipalRepository principals = mock(ApiPrincipalRepository.class);
    final Clock clock = Clock.fixed(Instant.parse("2027-01-04T15:00:00Z"), ZoneOffset.UTC);
    final ApiAccessService access = new ApiAccessService(principals, mock(AccountService.class),
            new SecurityProperties(HASH), clock);

    @Test
    void theLastActiveAdminCannotBeRevoked() {
        ApiPrincipal admin = new ApiPrincipal("bootstrap-admin", HASH, ApiRole.ADMIN, Set.of(), clock.instant());
        when(principals.findById(1L)).thenReturn(Optional.of(admin));
        when(principals.countByRoleAndRevokedAtIsNull(ApiRole.ADMIN)).thenReturn(1L);

        assertThatThrownBy(() -> access.revoke(1L)).isInstanceOf(ConflictException.class)
                .hasMessageContaining("last");
        assertThat(admin.active()).isTrue();

        when(principals.countByRoleAndRevokedAtIsNull(ApiRole.ADMIN)).thenReturn(2L);
        access.revoke(1L);
        assertThat(admin.active()).isFalse();
    }

    @Test
    void aDuplicateNameFromAConcurrentInsertIsAConflict() {
        when(principals.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_name"));
        assertThatThrownBy(() -> access.issue("racer", ApiRole.VIEWER, Set.of()))
                .isInstanceOf(ConflictException.class).hasMessageContaining("racer");
    }

    @Test
    void anInstanceThatLosesTheBootstrapRaceStartsNormally() {
        ApiPrincipal winner = new ApiPrincipal("bootstrap-admin", HASH, ApiRole.ADMIN, Set.of(), clock.instant());
        when(principals.findByTokenSha256(HASH)).thenReturn(Optional.empty(), Optional.of(winner));
        when(principals.save(any())).thenThrow(new DataIntegrityViolationException("uk_token"));

        access.bootstrap();
    }

    @Test
    void aBootstrapInsertThatFailsForAnotherReasonStillFails() {
        when(principals.findByTokenSha256(HASH)).thenReturn(Optional.empty());
        when(principals.save(any())).thenThrow(new DataIntegrityViolationException("disk"));

        assertThatThrownBy(access::bootstrap).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void aNewHashCreatesARecoveryAdminAlongsideTheLostOne() {
        when(principals.findByTokenSha256(HASH)).thenReturn(Optional.empty());
        when(principals.existsByRoleAndRevokedAtIsNull(ApiRole.ADMIN)).thenReturn(true);
        when(principals.existsByName("bootstrap-admin")).thenReturn(true);

        access.bootstrap();

        ArgumentCaptor<ApiPrincipal> saved = ArgumentCaptor.forClass(ApiPrincipal.class);
        verify(principals).save(saved.capture());
        assertThat(saved.getValue().getName()).startsWith("bootstrap-admin-");
        assertThat(saved.getValue().getRole()).isEqualTo(ApiRole.ADMIN);
    }

    @Test
    void aHashAlreadyOnFileCreatesNothing() {
        ApiPrincipal revoked = new ApiPrincipal("bootstrap-admin", HASH, ApiRole.ADMIN, Set.of(), clock.instant());
        when(principals.findByTokenSha256(HASH)).thenReturn(Optional.of(revoked));

        access.bootstrap();

        verify(principals, never()).save(any());
    }
}
