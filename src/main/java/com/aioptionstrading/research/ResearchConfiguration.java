package com.aioptionstrading.research;

import com.aioptionstrading.marketdata.unusualwhales.RequestBudget;
import com.aioptionstrading.research.optionomega.AccessTokenSource;
import com.aioptionstrading.research.optionomega.McpClient;
import com.aioptionstrading.research.optionomega.McpTransport;
import com.aioptionstrading.research.optionomega.OptionOmegaProperties;
import com.aioptionstrading.research.optionomega.OptionOmegaProvider;
import com.aioptionstrading.research.optionomega.oauth.OAuthDiscovery;
import com.aioptionstrading.research.optionomega.oauth.OAuthHttp;
import com.aioptionstrading.research.optionomega.oauth.OAuthSignInRepository;
import com.aioptionstrading.research.optionomega.oauth.OptionOmegaAccess;
import com.aioptionstrading.research.optionomega.oauth.OptionOmegaOAuth;
import com.aioptionstrading.research.optionomega.oauth.SignInStore;
import com.aioptionstrading.research.optionomega.oauth.TokenCipher;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires research. Option Omega is the primary provider and connects only when
 * {@code integrations.option-omega.enabled=true}. The fallback is a bean named
 * {@code researchFallback}; without one, requests Option Omega cannot run come back unavailable.
 */
@Configuration(proxyBeanMethods = false)
public class ResearchConfiguration {

    @Bean
    McpTransport optionOmegaTransport() {
        return McpTransport.jdk(Duration.ofSeconds(10));
    }

    @Bean
    OAuthHttp optionOmegaOAuthHttp() {
        return OAuthHttp.jdk(Duration.ofSeconds(15));
    }

    /**
     * How the app proves who it is to Option Omega: a browser sign-in unless a fixed token is set.
     * Holds no sign-in while Option Omega is off.
     */
    @Bean
    OptionOmegaAccess optionOmegaAccess(OptionOmegaProperties properties, OAuthHttp oauthHttp,
            OAuthSignInRepository signIns, ObjectMapper json, Clock clock) {
        if (!properties.enabled()) {
            return new OptionOmegaAccess(null, null);
        }
        if (properties.usesFixedToken()) {
            return new OptionOmegaAccess(AccessTokenSource.fixed(properties.token()), null);
        }
        OptionOmegaProperties.OAuth oauth = properties.oauth();
        OptionOmegaOAuth signIn = new OptionOmegaOAuth(properties.mcpUrl(), oauth.redirectUri(), oauth.clientId(),
                oauth.scope(), TokenCipher.fromBase64(oauth.tokenKey()), new OAuthDiscovery(oauthHttp, json), oauthHttp,
                SignInStore.jpa(signIns), json, clock);
        return new OptionOmegaAccess(signIn, signIn);
    }

    @Bean
    OptionOmegaProvider optionOmegaProvider(OptionOmegaProperties properties, McpTransport transport,
            OptionOmegaAccess access, ObjectMapper json, Clock clock) {
        McpClient client = properties.enabled()
                ? new McpClient(properties.mcpUrl(), access.tokens(), properties.requestTimeout(), transport, json)
                : null;
        return new OptionOmegaProvider(properties, client,
                new RequestBudget(properties.monthlyCallBudget(), clock), json, clock);
    }

    @Bean
    @ConditionalOnMissingBean(name = "researchFallback")
    ResearchProvider researchFallback(Clock clock) {
        return new UnavailableFallback(clock);
    }

    @Bean
    ResearchRouter researchRouter(OptionOmegaProvider optionOmegaProvider,
            @Qualifier("researchFallback") ResearchProvider researchFallback) {
        return new ResearchRouter(optionOmegaProvider, researchFallback);
    }

    @Bean
    ExperimentService experimentService(ResearchRouter researchRouter, ExperimentRepository experiments, Clock clock) {
        return new ExperimentService(researchRouter, experiments, clock);
    }
}
