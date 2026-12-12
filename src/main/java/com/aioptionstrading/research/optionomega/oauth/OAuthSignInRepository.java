package com.aioptionstrading.research.optionomega.oauth;

import org.springframework.data.jpa.repository.JpaRepository;

public interface OAuthSignInRepository extends JpaRepository<OAuthSignIn, String> {
}
