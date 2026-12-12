package com.aioptionstrading.research.optionomega.oauth;

import com.aioptionstrading.research.optionomega.AccessTokenSource;

/**
 * The credential the Option Omega client uses, and the browser sign-in behind it when there is one.
 * Both are null while Option Omega is off; {@code signIn} is null when a fixed token is set.
 */
public record OptionOmegaAccess(AccessTokenSource tokens, OptionOmegaOAuth signIn) {
}
