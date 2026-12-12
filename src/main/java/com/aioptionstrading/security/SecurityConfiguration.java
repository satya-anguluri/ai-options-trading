package com.aioptionstrading.security;

import com.aioptionstrading.api.v1.ApiV1;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Every API call needs a bearer token, and anything not listed here is denied. Account routes are
 * scoped to the accounts a principal was granted; only admins open accounts and manage access.
 * Health probes stay open for the load balancer.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfiguration {

    @Bean
    SecurityFilterChain api(HttpSecurity http, ApiAccessService access) throws Exception {
        String accounts = ApiV1.BASE + "/accounts";
        http.csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new BearerTokenFilter(access), AnonymousAuthenticationFilter.class)
                .exceptionHandling(e -> e.authenticationEntryPoint((request, response, failure) -> {
                    // RFC 6750: a 401 names the scheme the caller should use.
                    response.setHeader("WWW-Authenticate", "Bearer");
                    response.setStatus(HttpStatus.UNAUTHORIZED.value());
                }))
                .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives("default-src 'none'")))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.GET, ApiV1.BASE + "/system").authenticated()
                        .requestMatchers(ApiV1.BASE + "/admin/**").hasRole("ADMIN")
                        .requestMatchers(HttpMethod.POST, accounts).hasRole("ADMIN")
                        .requestMatchers(accounts + "/{accountId}", accounts + "/{accountId}/**")
                                .access(new AccountAccess())
                        .requestMatchers("/error").permitAll()
                        .anyRequest().denyAll());
        return http.build();
    }

    /** No username and password login exists; this stops Spring Boot from making a default user. */
    @Bean
    UserDetailsService noPasswordUsers() {
        return new InMemoryUserDetailsManager();
    }
}
