package com.aioptionstrading.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.config.TradingProperties.BrokerCredentials;
import com.aioptionstrading.config.TradingProperties.Environment;
import com.aioptionstrading.config.TradingProperties.LiveEnvironment;
import org.junit.jupiter.api.Test;

class TradingEnvironmentGuardTest {

    private static final BrokerCredentials KEYS = new BrokerCredentials("key", "secret");

    private static TradingProperties props(TradingMode mode, BrokerCredentials paper, boolean liveEnabled,
            BrokerCredentials live) {
        return new TradingProperties(mode, new Environment(null, paper), new LiveEnvironment(liveEnabled, null, live));
    }

    @Test
    void paperIsTheSafeDefault() {
        TradingEnvironmentGuard guard = new TradingEnvironmentGuard(
                props(TradingMode.PAPER, KEYS, false, BrokerCredentials.NONE));
        assertThat(guard.runtimeMode()).isEqualTo(TradingMode.PAPER);
        assertThat(guard.liveTradingEnabled()).isFalse();
    }

    @Test
    void paperRuntimeRefusesLiveCredentials() {
        assertThatThrownBy(() -> new TradingEnvironmentGuard(props(TradingMode.PAPER, KEYS, false, KEYS)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Live brokerage credentials");
    }

    @Test
    void paperRuntimeRefusesLiveSwitch() {
        assertThatThrownBy(() -> new TradingEnvironmentGuard(
                props(TradingMode.PAPER, BrokerCredentials.NONE, true, BrokerCredentials.NONE)))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void liveRuntimeRequiresExplicitOptIn() {
        assertThatThrownBy(() -> new TradingEnvironmentGuard(
                props(TradingMode.LIVE, BrokerCredentials.NONE, false, KEYS)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("trading.live.enabled=true");
    }

    @Test
    void liveRuntimeRefusesPaperCredentials() {
        assertThatThrownBy(() -> new TradingEnvironmentGuard(props(TradingMode.LIVE, KEYS, true, KEYS)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Paper brokerage credentials");
    }

    @Test
    void accountsMustMatchRuntimeMode() {
        TradingEnvironmentGuard guard = new TradingEnvironmentGuard(
                props(TradingMode.PAPER, BrokerCredentials.NONE, false, BrokerCredentials.NONE));
        assertThatCode(() -> guard.requireRuntimeMode(TradingMode.PAPER)).doesNotThrowAnyException();
        assertThatThrownBy(() -> guard.requireRuntimeMode(TradingMode.LIVE))
                .isInstanceOf(TradingModeViolationException.class);
    }

    @Test
    void credentialsNeverPrintSecrets() {
        assertThat(KEYS.toString()).doesNotContain("secret=secret").doesNotContain("keyId=key").contains("***");
    }
}
