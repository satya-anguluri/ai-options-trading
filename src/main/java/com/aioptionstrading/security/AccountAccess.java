package com.aioptionstrading.security;

import java.util.function.Supplier;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

/**
 * Allows a request under {@code /accounts/{accountId}} only for a principal that reaches that
 * account: reads need {@code VIEWER}, anything else needs {@code OPERATOR}.
 */
final class AccountAccess implements AuthorizationManager<RequestAuthorizationContext> {

    @Override
    public AuthorizationDecision check(Supplier<Authentication> authentication, RequestAuthorizationContext context) {
        Authentication auth = authentication.get();
        if (auth == null || !(auth.getPrincipal() instanceof ApiPrincipal p)) {
            return new AuthorizationDecision(false);
        }
        long accountId;
        try {
            accountId = Long.parseLong(context.getVariables().get("accountId"));
        } catch (NumberFormatException e) {
            return new AuthorizationDecision(false);
        }
        String method = context.getRequest().getMethod();
        boolean read = HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method);
        ApiRole needed = read ? ApiRole.VIEWER : ApiRole.OPERATOR;
        return new AuthorizationDecision(p.canReach(accountId) && p.getRole().atLeast(needed));
    }
}
