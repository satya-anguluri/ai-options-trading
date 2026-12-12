package com.aioptionstrading.research.optionomega.oauth;

import java.util.Optional;

/** Keeps one provider's sign-in. The JPA version is used in the app; tests use a map. */
public interface SignInStore {

    Optional<OAuthSignIn> load(String provider);

    void save(OAuthSignIn signIn);

    void delete(String provider);

    static SignInStore jpa(OAuthSignInRepository repository) {
        return new SignInStore() {
            @Override
            public Optional<OAuthSignIn> load(String provider) {
                return repository.findById(provider);
            }

            @Override
            public void save(OAuthSignIn signIn) {
                repository.save(signIn);
            }

            @Override
            public void delete(String provider) {
                repository.deleteById(provider);
            }
        };
    }
}
