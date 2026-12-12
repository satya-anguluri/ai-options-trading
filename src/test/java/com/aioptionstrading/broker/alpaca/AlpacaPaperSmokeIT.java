package com.aioptionstrading.broker.alpaca;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.broker.BrokerAccount;
import com.aioptionstrading.broker.MarketClock;
import com.aioptionstrading.broker.Sleeper;
import com.aioptionstrading.broker.TradingDay;
import com.aioptionstrading.config.TradingProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Optional check against your own Alpaca paper account. Skipped unless you run it yourself with
 * {@code ALPACA_PAPER_SMOKE_TEST=true} and your paper keys; it never runs in CI. It only reads:
 * the account, positions, open orders, the clock, the calendar and a few SPY contracts. It places
 * no orders and prints no keys.
 *
 * <pre>
 * ALPACA_PAPER_SMOKE_TEST=true TRADING_PAPER_BROKER_KEY_ID=... TRADING_PAPER_BROKER_SECRET=... \
 *   mvn -B verify -Dit.test=AlpacaPaperSmokeIT
 * </pre>
 */
@EnabledIfEnvironmentVariable(named = "ALPACA_PAPER_SMOKE_TEST", matches = "true")
class AlpacaPaperSmokeIT {

    @Test
    void readsThePaperAccount() {
        TradingProperties trading = new TradingProperties(TradingMode.PAPER,
                new TradingProperties.Environment(null, new TradingProperties.BrokerCredentials(
                        System.getenv("TRADING_PAPER_BROKER_KEY_ID"), System.getenv("TRADING_PAPER_BROKER_SECRET"))),
                new TradingProperties.LiveEnvironment(false, null, null));
        AlpacaPaperBroker broker = AlpacaPaperBroker.create(trading, AlpacaProperties.defaults(),
                AlpacaHttp.jdk(Duration.ofSeconds(10)), Clock.systemUTC(), Sleeper.REAL, new ObjectMapper());

        BrokerAccount account = broker.account();
        MarketClock clock = broker.clock();
        LocalDate today = LocalDate.now();
        List<TradingDay> days = broker.calendar(today, today.plusDays(14));
        int positions = broker.positions().size();
        int open = broker.openOrders().size();
        int contracts = broker.optionContracts("SPY", today, today.plusDays(7)).size();

        System.out.printf("Alpaca paper: status %s, options level %s (approved %s), market %s%n",
                account.status(), account.optionsLevel(), account.optionsApprovedLevel(),
                clock.open() ? "open" : "closed");
        System.out.printf("  %d positions, %d open orders, %d trading days in the next two weeks, %d SPY contracts%n",
                positions, open, days.size(), contracts);
        assertThat(account.accountId()).isNotBlank();
        assertThat(days).isNotEmpty();
    }
}
