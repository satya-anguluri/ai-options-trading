package com.aioptionstrading.security;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ApiPrincipalRepository extends JpaRepository<ApiPrincipal, Long> {

    Optional<ApiPrincipal> findByTokenSha256(String tokenSha256);

    boolean existsByRoleAndRevokedAtIsNull(ApiRole role);

    long countByRoleAndRevokedAtIsNull(ApiRole role);

    boolean existsByName(String name);
}
