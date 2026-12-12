package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.NOW;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.clock;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.fixture;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.ok;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.properties;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.EarningsReport;
import com.aioptionstrading.marketdata.EconomicEvent;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.MarketTidePoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.SessionClose;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.FakeTransport;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.RecordingSleeper;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class UnusualWhalesMarketDataTest {

    private final FakeTransport transport = new FakeTransport();

    private UnusualWhalesMarketData marketData() {
        UnusualWhalesClient client = new UnusualWhalesClient(properties(null), transport,
                new RequestBudget(null, clock()), new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock()),
                new RecordingSleeper(), UwTestSupport.JSON);
        return new UnusualWhalesMarketData(client, clock());
    }

    @Test
    void quoteCarriesItsSourceAndTapeTime() {
        transport.then(ok(fixture("stock-state.json")));

        UnderlyingQuote quote = marketData().quote("aapl");

        assertThat(transport.uris.get(0).getPath()).isEqualTo("/api/stock/AAPL/stock-state");
        assertThat(quote.ticker()).isEqualTo("AAPL");
        assertThat(quote.last()).isEqualByComparingTo("56.79");
        assertThat(quote.previousClose()).isEqualByComparingTo("55.69");
        assertThat(quote.totalVolume()).isEqualTo(13_774_488L);
        assertThat(quote.session()).isEqualTo("postmarket");
        assertThat(quote.provenance().provider()).isEqualTo("unusual_whales");
        assertThat(quote.provenance().endpoint()).isEqualTo("/api/stock/AAPL/stock-state");
        assertThat(quote.provenance().asOf()).isEqualTo(Instant.parse("2023-09-07T20:11:00Z"));
        assertThat(quote.provenance().receivedAt()).isEqualTo(NOW);
        assertThat(quote.provenance().isStaleAt(NOW, Duration.ofMinutes(15))).isTrue();
    }

    @Test
    void optionChainNormalizesQuotesGreeksAndOpenInterest() {
        transport.then(ok(fixture("option-contracts-page0.json")));

        UnusualWhalesMarketData.OptionChain chain = marketData().optionChain("AAPL", LocalDate.of(2024, 2, 2), 3);

        assertThat(transport.uris.get(0).getQuery()).isEqualTo("expiry=2024-02-02&limit=500&page=0");
        assertThat(chain.complete()).isTrue();
        assertThat(chain.skippedRows()).isEqualTo(1);
        assertThat(chain.contracts()).hasSize(2);

        OptionContractSnapshot call = chain.contracts().get(0);
        assertThat(call.symbol()).isEqualTo(new OccSymbol("AAPL", LocalDate.of(2024, 2, 2), OptionRight.CALL,
                new BigDecimal("185")));
        assertThat(call.bid()).isEqualByComparingTo("1.28");
        assertThat(call.ask()).isEqualByComparingTo("1.32");
        assertThat(call.mid()).isEqualByComparingTo("1.30");
        assertThat(call.impliedVolatility()).isEqualByComparingTo("0.35");
        assertThat(call.delta()).isEqualByComparingTo("0.42");
        assertThat(call.theta()).isEqualByComparingTo("-0.058");
        assertThat(call.volume()).isEqualTo(2400L);
        assertThat(call.openInterest()).isEqualTo(5000L);
        assertThat(call.previousOpenInterest()).isEqualTo(4800L);
        assertThat(call.provenance().asOf()).isEqualTo(Instant.parse("2024-02-01T20:59:58Z"));
        assertThat(call.provenance().isStaleAt(NOW, Duration.ofMinutes(1))).isFalse();

        OptionContractSnapshot put = chain.contracts().get(1);
        assertThat(put.symbol().right()).isEqualTo(OptionRight.PUT);
        assertThat(put.delta()).isNull();
        assertThat(put.impliedVolatility()).isNull();
        assertThat(put.provenance().asOf()).isNull();
        assertThat(put.provenance().isStaleAt(NOW, Duration.ofDays(1))).isTrue();
    }

    @Test
    void impliedVolatilityTermStructure() {
        transport.then(ok(fixture("interpolated-iv.json")));

        List<ImpliedVolatilityPoint> points = marketData().impliedVolatility("SPY");

        assertThat(points).extracting(ImpliedVolatilityPoint::days).containsExactly(1, 5, 30);
        ImpliedVolatilityPoint month = points.get(2);
        assertThat(month.impliedVolatility()).isEqualByComparingTo("0.299");
        assertThat(month.impliedMove()).isEqualByComparingTo("0.058");
        assertThat(month.percentile()).isEqualByComparingTo("77.193");
        assertThat(month.tradingDate()).isEqualTo(LocalDate.of(2025, 5, 30));
        assertThat(month.provenance().asOf()).isEqualTo(Instant.parse("2025-05-30T20:00:00Z"));
    }

    @Test
    void flowAlertsAreNormalizedAndDeduplicated() {
        transport.then(ok(fixture("flow-alerts.json")));

        List<FlowAlert> alerts = marketData().flowAlerts(List.of("msft", "spy"), Instant.parse("2023-12-12T00:00:00Z"),
                500);

        assertThat(transport.uris.get(0).getQuery())
                .isEqualTo("ticker_symbol=MSFT,SPY&newer_than=2023-12-12T00:00:00Z&limit=200");
        assertThat(alerts).hasSize(2);
        FlowAlert msft = alerts.get(0);
        assertThat(msft.contract().compact()).isEqualTo("MSFT231222C00375000");
        assertThat(msft.rule()).isEqualTo("RepeatedHits");
        assertThat(msft.premium()).isEqualByComparingTo("186705");
        assertThat(msft.askSidePremium()).isEqualByComparingTo("151875");
        assertThat(msft.size()).isEqualTo(461L);
        assertThat(msft.sweep()).isTrue();
        assertThat(msft.underlyingPrice()).isEqualByComparingTo("372.99");
        assertThat(msft.provenance().asOf()).isEqualTo(Instant.parse("2023-12-12T16:35:52.168Z"));
        assertThat(alerts.get(1).contract().right()).isEqualTo(OptionRight.PUT);
    }

    @Test
    void streamedFlowAlertUsesItsIdAndExecutionTime() throws Exception {
        var frame = UwTestSupport.JSON.readTree(fixture("socket-flow-alert.json"));

        FlowAlert alert = marketData().flowAlert(frame.get(1), "socket:flow-alerts", true);

        assertThat(alert.key()).isEqualTo("29ed5829-e4ce-4934-876b-51985d2f9b70");
        assertThat(alert.rule()).isEqualTo("RepeatedHitsDescendingFill");
        assertThat(alert.premium()).isEqualByComparingTo("36466");
        assertThat(alert.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1726670212748L));
    }

    @Test
    void theRegularSessionCloseComesFromThatDaysRegularCandleOnly() {
        transport.then(ok("""
                {"data":[
                 {"date":"2023-09-07","market_time":"r","open":"55","high":"57","low":"54","close":"56.10"},
                 {"date":"2023-09-08","market_time":"pr","open":"56","high":"56.5","low":"55.8","close":"56.20"},
                 {"date":"2023-09-08","market_time":"r","open":"56.2","high":"58","low":"56","close":"57.31"},
                 {"date":"2023-09-08","market_time":"po","open":"57.3","high":"57.4","low":"55","close":"55.02"}]}
                """));

        SessionClose close = marketData().regularSessionClose("aapl", LocalDate.of(2023, 9, 8));

        assertThat(transport.uris.get(0).getPath()).isEqualTo("/api/stock/AAPL/ohlc/1d");
        assertThat(transport.uris.get(0).getQuery()).contains("end_date=2023-09-08");
        assertThat(close.close()).isEqualByComparingTo("57.31");
        assertThat(close.tradingDate()).isEqualTo(LocalDate.of(2023, 9, 8));
        assertThat(close.provenance().asOf()).isEqualTo(Instant.parse("2023-09-08T20:00:00Z"));
    }

    @Test
    void noRegularCandleForTheDayMeansNoClose() {
        transport.then(ok("""
                {"data":[{"date":"2023-09-07","market_time":"r","close":"56.10"},
                 {"date":"2023-09-08","market_time":"po","close":"55.02"}]}"""));
        assertThat(marketData().regularSessionClose("AAPL", LocalDate.of(2023, 9, 8))).isNull();
    }

    @Test
    void marketTideByInterval() {
        transport.then(ok(fixture("market-tide.json")));

        List<MarketTidePoint> tide = marketData().marketTide(LocalDate.of(2023, 9, 8));

        assertThat(transport.uris.get(0).getQuery()).isEqualTo("date=2023-09-08");
        assertThat(tide).hasSize(2);
        assertThat(tide.get(1).netCallPremium()).isEqualByComparingTo("4907138");
        assertThat(tide.get(1).netPutPremium()).isEqualByComparingTo("-1709539");
        assertThat(tide.get(1).netVolume()).isEqualTo(64312L);
        assertThat(tide.get(1).provenance().asOf()).isEqualTo(Instant.parse("2023-09-08T13:31:00Z"));
    }

    @Test
    void newsSkipsEmptyHeadlines() {
        transport.then(ok(fixture("news-headlines.json")));

        List<NewsHeadline> news = marketData().news("XYZ", 1000);

        assertThat(transport.uris.get(0).getQuery()).isEqualTo("ticker=XYZ&limit=100");
        assertThat(news).singleElement().satisfies(h -> {
            assertThat(h.source()).isEqualTo("BusinessWire");
            assertThat(h.tickers()).containsExactly("XYZ", "EXMP");
            assertThat(h.major()).isTrue();
            assertThat(h.sentiment()).isEqualTo("positive");
        });
    }

    @Test
    void earningsKeepConfirmedAndEstimatedDatesApart() {
        transport.then(ok(fixture("earnings.json")));

        List<EarningsReport> reports = marketData().earnings("AAPL");

        assertThat(transport.uris.get(0).getPath()).isEqualTo("/api/earnings/AAPL");
        assertThat(reports).hasSize(2);
        assertThat(reports.get(0).dateConfirmed()).isTrue();
        assertThat(reports.get(0).actualEps()).isEqualByComparingTo("2.45");
        assertThat(reports.get(0).expectedMovePct()).isEqualByComparingTo("0.0359");
        assertThat(reports.get(1).dateConfirmed()).isFalse();
        assertThat(reports.get(1).actualEps()).isNull();
        assertThat(reports.get(1).reportDate()).isEqualTo(LocalDate.of(2025, 2, 1));
    }

    @Test
    void economicCalendar() {
        transport.then(ok(fixture("economic-calendar.json")));

        List<EconomicEvent> events = marketData().economicCalendar();

        assertThat(events).extracting(EconomicEvent::type).containsExactly("report", "fomc");
        assertThat(events.get(0).startsAt()).isEqualTo(Instant.parse("2023-12-22T15:00:00Z"));
        assertThat(events.get(1).forecast()).isNull();
        assertThat(events.get(1).period()).isNull();
    }
}
