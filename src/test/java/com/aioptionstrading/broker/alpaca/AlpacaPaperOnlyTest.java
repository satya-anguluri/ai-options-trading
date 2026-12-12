package com.aioptionstrading.broker.alpaca;

import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.JSON;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.KEY_ID;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.NOW;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.SECRET;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.paperTrading;
import static com.aioptionstrading.broker.alpaca.AlpacaTestSupport.properties;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeClock;
import com.aioptionstrading.broker.alpaca.AlpacaTestSupport.FakeHttp;
import com.aioptionstrading.config.TradingProperties;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

/** The paper broker must not be able to reach a live account, whatever it is configured with. */
class AlpacaPaperOnlyTest {

    private final FakeHttp http = new FakeHttp();
    private final FakeClock clock = new FakeClock(NOW);

    private AlpacaPaperBroker create(TradingProperties trading) {
        return AlpacaPaperBroker.create(trading, properties(190), http, clock, clock.sleeper(), JSON);
    }

    @Test
    void usesThePaperHostWhenNoAddressIsSet() {
        assertThat(AlpacaPaperBroker.paperUrl(null)).isEqualTo(AlpacaPaperBroker.PAPER_URL);
        assertThat(AlpacaPaperBroker.paperUrl(" ")).isEqualTo(AlpacaPaperBroker.PAPER_URL);
        assertThat(AlpacaPaperBroker.paperUrl("https://paper-api.alpaca.markets/")).isEqualTo(AlpacaPaperBroker.PAPER_URL);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://api.alpaca.markets",
            "http://paper-api.alpaca.markets",
            "https://paper-api.alpaca.markets.example.com",
            "https://paper-api.alpaca.markets:8443",
            "https://user@paper-api.alpaca.markets",
            "https://paper-api.alpaca.markets/v2",
            "https://example.com",
            "not a url"})
    void refusesAnyOtherAddress(String url) {
        assertThatThrownBy(() -> create(paperTrading(url)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("broker-base-url");
    }

    @Test
    void refusesALiveRuntime() {
        TradingProperties live = new TradingProperties(TradingMode.LIVE,
                new TradingProperties.Environment(null, null),
                new TradingProperties.LiveEnvironment(true, "https://paper-api.alpaca.markets",
                        new TradingProperties.BrokerCredentials(KEY_ID, SECRET)));

        assertThatThrownBy(() -> create(live)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("trading.mode=PAPER");
    }

    @Test
    void refusesToStartWhileLiveTradingIsSwitchedOn() {
        TradingProperties mixed = new TradingProperties(TradingMode.PAPER,
                new TradingProperties.Environment(null, new TradingProperties.BrokerCredentials(KEY_ID, SECRET)),
                new TradingProperties.LiveEnvironment(true, null, null));

        assertThatThrownBy(() -> create(mixed)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("trading.live.enabled");
    }

    @Test
    void needsBothPaperKeysAndNamesTheMissingOneWithoutShowingTheOther() {
        TradingProperties noSecret = new TradingProperties(TradingMode.PAPER,
                new TradingProperties.Environment(null, new TradingProperties.BrokerCredentials(KEY_ID, null)),
                new TradingProperties.LiveEnvironment(false, null, null));

        assertThatThrownBy(() -> create(noSecret)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("secret")
                .hasMessageNotContaining(KEY_ID);
    }

    @Test
    void neverReadsTheLiveKeys() {
        TradingProperties onlyLiveKeys = new TradingProperties(TradingMode.PAPER,
                new TradingProperties.Environment(null, null),
                new TradingProperties.LiveEnvironment(false, null,
                        new TradingProperties.BrokerCredentials(KEY_ID, SECRET)));

        assertThatThrownBy(() -> create(onlyLiveKeys)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("paper");
    }
}
