package com.aioptionstrading.research.optionomega;

import com.aioptionstrading.research.StrategyKind;
import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for Option Omega research over MCP. Off unless {@code enabled}. The app either signs in
 * to Option Omega in a browser ({@code oauth}, the way Option Omega's server works) or, for a server
 * that hands out fixed tokens, sends {@code OPTION_OMEGA_MCP_TOKEN}. Secrets are left out of
 * {@link #toString()} and every error.
 *
 * <p>Nothing about the server is assumed. The operator names the tool that runs backtests and the
 * strategy families they have checked it supports, after listing the tools with the opt-in check
 * described in docs/option-omega.md.
 *
 * @param backtestTool name of the tool that runs a backtest, as the server lists it
 * @param verifiedStrategies strategy families confirmed to work through that tool
 * @param argumentNames renames this platform's request fields to the tool's argument names
 * @param monthlyCallBudget most tool calls per month (New York time), or {@code null} for no local cap
 * @param capabilityTtl how long a tool listing is trusted before it is checked again
 * @param oauth browser sign-in settings, used when no fixed token is set
 */
@ConfigurationProperties("integrations.option-omega")
public record OptionOmegaProperties(
        @DefaultValue("false") boolean enabled,
        URI mcpUrl,
        String token,
        String backtestTool,
        Set<StrategyKind> verifiedStrategies,
        List<String> datasets,
        LocalDate coverageStart,
        LocalDate coverageEnd,
        Map<String, String> argumentNames,
        Integer monthlyCallBudget,
        @DefaultValue("120s") Duration requestTimeout,
        @DefaultValue("1h") Duration capabilityTtl,
        OAuth oauth) {

    /**
     * Browser sign-in.
     *
     * @param redirectUri this app's callback, {@code https://<your host>/api/v1/option-omega/callback}
     * @param clientId a client id Option Omega issued, when it does not let apps register themselves
     * @param scope scopes to ask for, if Option Omega wants any
     * @param tokenKey base64 of 32 random bytes; the stored sign-in is encrypted with it
     */
    public record OAuth(URI redirectUri, String clientId, String scope, String tokenKey) {

        @Override
        public String toString() {
            return "OAuth[redirectUri=" + redirectUri + ", clientId=" + clientId + ", scope=" + scope + "]";
        }
    }

    public OptionOmegaProperties(boolean enabled, URI mcpUrl, String token, String backtestTool,
            Set<StrategyKind> verifiedStrategies, List<String> datasets, LocalDate coverageStart, LocalDate coverageEnd,
            Map<String, String> argumentNames, Integer monthlyCallBudget, Duration requestTimeout,
            Duration capabilityTtl) {
        this(enabled, mcpUrl, token, backtestTool, verifiedStrategies, datasets, coverageStart, coverageEnd,
                argumentNames, monthlyCallBudget, requestTimeout, capabilityTtl, null);
    }

    @ConstructorBinding
    public OptionOmegaProperties {
        boolean fixedToken = token != null && !token.isBlank();
        verifiedStrategies = verifiedStrategies == null ? Set.of() : Set.copyOf(verifiedStrategies);
        datasets = datasets == null ? List.of() : List.copyOf(datasets);
        argumentNames = argumentNames == null ? Map.of() : Map.copyOf(argumentNames);
        if (monthlyCallBudget != null && monthlyCallBudget < 1) {
            throw new IllegalArgumentException("monthlyCallBudget must be positive when set");
        }
        if (enabled && (mcpUrl == null || !"https".equals(mcpUrl.getScheme()))) {
            throw new IllegalStateException("Option Omega is enabled but OPTION_OMEGA_MCP_URL is not an https address");
        }
        if (enabled && !fixedToken && (oauth == null || oauth.redirectUri() == null)) {
            throw new IllegalStateException("Option Omega is enabled but neither OPTION_OMEGA_OAUTH_REDIRECT_URI"
                    + " (browser sign-in) nor OPTION_OMEGA_MCP_TOKEN is set");
        }
        if (enabled && !fixedToken && (oauth.tokenKey() == null || oauth.tokenKey().isBlank())) {
            throw new IllegalStateException("Option Omega browser sign-in needs OPTION_OMEGA_TOKEN_KEY");
        }
    }

    /** True when a fixed token is set; otherwise the app signs in in a browser. */
    public boolean usesFixedToken() {
        return token != null && !token.isBlank();
    }

    public static OptionOmegaProperties disabled() {
        return new OptionOmegaProperties(false, null, null, null, null, null, null, null, null, null,
                Duration.ofSeconds(120), Duration.ofHours(1));
    }

    @Override
    public String toString() {
        return "OptionOmegaProperties[enabled=" + enabled + ", mcpUrl=" + mcpUrl + ", backtestTool=" + backtestTool
                + ", verifiedStrategies=" + verifiedStrategies + ", monthlyCallBudget=" + monthlyCallBudget
                + ", oauth=" + oauth + "]";
    }
}
