package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.NOW;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.clock;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.fixture;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.ok;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.properties;
import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.status;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.marketdata.CompanyFinancials;
import com.aioptionstrading.marketdata.CompanyFinancials.Period;
import com.aioptionstrading.marketdata.OptionContractSnapshot;
import com.aioptionstrading.marketdata.ProviderHealth;
import com.aioptionstrading.marketdata.StrikeExposure;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.FakeTransport;
import com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.RecordingSleeper;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class UnusualWhalesExposureAndFundamentalsTest {

    private static final LocalDate EXPIRY = LocalDate.of(2024, 2, 2);

    private final FakeTransport transport = new FakeTransport();
    private final RecordingSleeper sleeper = new RecordingSleeper();

    private UnusualWhalesMarketData marketData() {
        UnusualWhalesClient client = new UnusualWhalesClient(properties(null), transport,
                new RequestBudget(null, clock()), new ProviderHealth(UnusualWhalesClient.PROVIDER, true, clock()),
                sleeper, UwTestSupport.JSON);
        return new UnusualWhalesMarketData(client, clock());
    }

    @Test
    void exposureByStrikeIsSortedAndSplitByHowItWasEstimated() {
        transport.then(ok(fixture("spot-exposures-strike-page0.json")))
                .then(ok(fixture("spot-exposures-strike-page1.json")));

        UnusualWhalesMarketData.ExposureProfile profile =
                marketData().greekExposureByStrike("aapl", LocalDate.of(2024, 1, 18), 5);

        assertThat(transport.uris.get(0).getPath()).isEqualTo("/api/stock/AAPL/spot-exposures/strike");
        assertThat(profile.ticker()).isEqualTo("AAPL");
        assertThat(profile.complete()).isTrue();
        assertThat(profile.skippedRows()).isEqualTo(1);
        assertThat(profile.strikes()).extracting(StrikeExposure::strike)
                .usingElementComparator(java.math.BigDecimal::compareTo)
                .containsExactly(new java.math.BigDecimal("185"), new java.math.BigDecimal("190"));

        StrikeExposure atTheMoney = profile.strikes().get(0);
        assertThat(atTheMoney.spotPrice()).isEqualByComparingTo("185.12");
        assertThat(atTheMoney.gamma().byOpenInterest()).isEqualByComparingTo("5000000.25");
        assertThat(atTheMoney.gamma().byVolume()).isEqualByComparingTo("300000");
        assertThat(atTheMoney.gamma().directional()).isEqualByComparingTo("2000");
        assertThat(atTheMoney.delta().byOpenInterest()).isEqualByComparingTo("50000000");
        assertThat(atTheMoney.charm().callOpenInterest()).isEqualByComparingTo("9000000");
        assertThat(atTheMoney.vanna().putOpenInterest()).isEqualByComparingTo("-5000000");
        assertThat(atTheMoney.provenance().endpoint()).isEqualTo("/api/stock/AAPL/spot-exposures/strike");
        assertThat(atTheMoney.provenance().asOf()).isEqualTo(Instant.parse("2024-01-18T20:58:02Z"));
        assertThat(atTheMoney.provenance().receivedAt()).isEqualTo(NOW);

        StrikeExposure missingPutSide = profile.strikes().get(1);
        assertThat(missingPutSide.gamma().callOpenInterest()).isEqualByComparingTo("5124108.17");
        assertThat(missingPutSide.gamma().byOpenInterest()).isNull();
        assertThat(missingPutSide.charm().callAsk()).isNull();

        // Strikes missing a side are left out of the total rather than counted as zero.
        assertThat(profile.totalGammaByOpenInterest()).isEqualByComparingTo("5000000.25");
        assertThat(profile.totalGammaByVolume()).isEqualByComparingTo("390000.25");
    }

    @Test
    void exposurePagingGoesOnPastAShortPageUntilAnEmptyOne() {
        transport.then(ok(fixture("spot-exposures-strike-page0.json")))
                .then(ok(fixture("spot-exposures-strike-page1.json")));

        marketData().greekExposureByStrike("AAPL", LocalDate.of(2024, 1, 18), 5);

        assertThat(transport.uris).hasSize(2);
        assertThat(transport.uris.get(0).getQuery()).isEqualTo("date=2024-01-18&limit=500&page=0");
        assertThat(transport.uris.get(1).getQuery()).isEqualTo("date=2024-01-18&limit=500&page=1");
    }

    @Test
    void exposurePagingRetriesTheSamePageAfterA503() {
        transport.then(ok(fixture("spot-exposures-strike-page0.json")))
                .then(status(503, "{\"message\":\"retry later\"}", Map.of("Retry-After", List.of("2"))))
                .then(ok(fixture("spot-exposures-strike-page1.json")));

        UnusualWhalesMarketData.ExposureProfile profile = marketData().greekExposureByStrike("AAPL", null, 5);

        assertThat(profile.complete()).isTrue();
        assertThat(profile.tradingDate()).isNull();
        assertThat(transport.uris).extracting(java.net.URI::getQuery)
                .containsExactly("limit=500&page=0", "limit=500&page=1", "limit=500&page=1");
        assertThat(sleeper.delays).containsExactly(Duration.ofSeconds(2));
    }

    @Test
    void exposureProfileSaysWhenThePageCapCutItShort() {
        transport.then(ok(fixture("spot-exposures-strike-page0.json")));

        UnusualWhalesMarketData.ExposureProfile profile = marketData().greekExposureByStrike("AAPL", null, 1);

        assertThat(profile.complete()).isFalse();
        assertThat(profile.strikes()).hasSize(2);
        assertThat(transport.uris).hasSize(1);
    }

    @Test
    void charmAndVannaAreJoinedOntoTheChainByOptionSymbol() {
        transport.then(ok(fixture("option-contracts-page0.json"))).then(ok(fixture("greeks.json")));

        UnusualWhalesMarketData.OptionChain chain = marketData().optionChainWithCharmAndVanna("AAPL", EXPIRY, 3);

        assertThat(transport.uris.get(1).getPath()).isEqualTo("/api/stock/AAPL/greeks");
        assertThat(transport.uris.get(1).getQuery()).isEqualTo("expiry=2024-02-02");
        assertThat(chain.contracts()).hasSize(2);
        assertThat(chain.skippedRows()).isEqualTo(1);
        assertThat(chain.complete()).isTrue();

        OptionContractSnapshot call = chain.contracts().get(0);
        assertThat(call.symbol()).isEqualTo(OccSymbol.parse("AAPL240202C00185000"));
        assertThat(call.charm()).isEqualByComparingTo("9.32");
        assertThat(call.vanna()).isEqualByComparingTo("-0.91");
        // The contract's own quote and first-order Greeks are kept from the chain.
        assertThat(call.delta()).isEqualByComparingTo("0.42");
        assertThat(call.bid()).isEqualByComparingTo("1.28");

        OptionContractSnapshot put = chain.contracts().get(1);
        assertThat(put.symbol()).isEqualTo(OccSymbol.parse("AAPL240202P00150000"));
        assertThat(put.charm()).isNull();
        assertThat(put.vanna()).isEqualByComparingTo("0.12");
    }

    @Test
    void charmAndVannaKeepTheirOwnSourceAndDate() {
        transport.then(ok(fixture("option-contracts-page0.json"))).then(ok(fixture("greeks.json")));

        UnusualWhalesMarketData.OptionChain chain = marketData().optionChainWithCharmAndVanna("AAPL", EXPIRY, 3);

        // The put has no trade time, so its quote is undated, but its charm and vanna are dated by
        // the Greeks row's market date (as of that day's close).
        OptionContractSnapshot put = chain.contracts().get(1);
        assertThat(put.provenance().endpoint()).isEqualTo("/api/stock/AAPL/option-contracts");
        assertThat(put.provenance().asOf()).isNull();
        assertThat(put.charmVannaProvenance().endpoint()).isEqualTo("/api/stock/AAPL/greeks");
        assertThat(put.charmVannaProvenance().asOf()).isEqualTo(Instant.parse("2024-02-01T21:00:00Z"));
        assertThat(put.charmVannaProvenance().receivedAt()).isEqualTo(NOW);
        assertThat(put.charmVannaProvenance().isStaleAt(NOW, Duration.ofHours(1))).isFalse();
        assertThat(put.provenance().isStaleAt(NOW, Duration.ofHours(1))).isTrue();

        OptionContractSnapshot call = chain.contracts().get(0);
        assertThat(call.provenance().asOf()).isEqualTo(Instant.parse("2024-02-01T20:59:58Z"));
        assertThat(call.charmVannaProvenance().asOf()).isEqualTo(Instant.parse("2024-02-01T21:00:00Z"));
    }

    @Test
    void greeksRowsWithoutOptionSymbolsAreMatchedByStrikeAndSide() {
        transport.then(ok(fixture("option-contracts-page0.json")))
                .then(ok(fixture("greeks-without-symbols.json")));

        UnusualWhalesMarketData.OptionChain chain = marketData().optionChainWithCharmAndVanna("AAPL", EXPIRY, 3);

        OptionContractSnapshot call = chain.contracts().get(0);
        assertThat(call.charm()).isEqualByComparingTo("9.32");
        assertThat(call.vanna()).isEqualByComparingTo("-0.91");
        assertThat(call.charmVannaProvenance().endpoint()).isEqualTo("/api/stock/AAPL/greeks");

        // The $150 put matches the 2024-02-02 row, not the later expiry's row with the same strike.
        OptionContractSnapshot put = chain.contracts().get(1);
        assertThat(put.charm()).isEqualByComparingTo("0.4");
        assertThat(put.vanna()).isEqualByComparingTo("0.12");
    }

    @Test
    void contractsTheGreeksEndpointLeavesOutKeepNullCharmAndVanna() {
        transport.then(ok(fixture("option-contracts-page0.json"))).then(ok("{\"data\":[]}"));

        UnusualWhalesMarketData.OptionChain chain = marketData().optionChainWithCharmAndVanna("AAPL", EXPIRY, 3);

        assertThat(chain.contracts()).hasSize(2).allSatisfy(contract -> {
            assertThat(contract.charm()).isNull();
            assertThat(contract.vanna()).isNull();
            assertThat(contract.charmVannaProvenance()).isNull();
        });
    }

    @Test
    void charmAndVannaNeedOneExpiry() {
        assertThatThrownBy(() -> marketData().optionChainWithCharmAndVanna("AAPL", null, 3))
                .isInstanceOf(NullPointerException.class);
        assertThat(transport.uris).isEmpty();
    }

    @Test
    void plainOptionChainLeavesCharmAndVannaEmpty() {
        transport.then(ok(fixture("option-contracts-page0.json")));

        UnusualWhalesMarketData.OptionChain chain = marketData().optionChain("AAPL", EXPIRY, 3);

        assertThat(transport.uris).hasSize(1);
        assertThat(chain.contracts().get(0).charm()).isNull();
        assertThat(chain.contracts().get(0).vanna()).isNull();
        assertThat(chain.contracts().get(0).charmVannaProvenance()).isNull();
    }

    @Test
    void financialsAreNormalizedNewestFirst() {
        transport.then(ok(fixture("financials.json")));

        CompanyFinancials financials = marketData().financials("aapl");

        assertThat(transport.uris.get(0).getPath()).isEqualTo("/api/stock/AAPL/financials");
        assertThat(transport.uris.get(0).getQuery()).isNull();
        assertThat(financials.ticker()).isEqualTo("AAPL");
        assertThat(financials.provenance().endpoint()).isEqualTo("/api/stock/AAPL/financials");

        assertThat(financials.incomeStatements()).hasSize(2);
        CompanyFinancials.IncomeStatement latest = financials.incomeStatements().get(0);
        assertThat(latest.fiscalPeriodEnd()).isEqualTo(LocalDate.of(2023, 12, 30));
        assertThat(latest.period()).isEqualTo(Period.QUARTERLY);
        assertThat(latest.currency()).isEqualTo("USD");
        assertThat(latest.totalRevenue()).isEqualByComparingTo("119575000000");
        assertThat(latest.ebitda()).isNull();
        assertThat(financials.latestIncomeStatement(Period.ANNUAL).netIncome()).isEqualByComparingTo("96995000000");

        CompanyFinancials.BalanceSheet balance = financials.latestBalanceSheet(Period.QUARTERLY);
        assertThat(balance.shareholderEquity()).isEqualByComparingTo("74100000000");
        assertThat(balance.sharesOutstanding()).isEqualByComparingTo("15460223000");
        assertThat(financials.latestBalanceSheet(Period.ANNUAL)).isNull();

        CompanyFinancials.CashFlowStatement cash = financials.cashFlows().get(0);
        assertThat(cash.operatingCashFlow()).isEqualByComparingTo("39895000000");
        assertThat(cash.capitalExpenditures()).isEqualByComparingTo("2392000000");
        assertThat(cash.dividendsPaid()).isEqualByComparingTo("3825000000");

        CompanyFinancials.ReportedEarnings earnings = financials.earnings().get(0);
        assertThat(earnings.reportDate()).isEqualTo(LocalDate.of(2024, 2, 1));
        assertThat(earnings.reportedEps()).isEqualByComparingTo("2.18");
        assertThat(earnings.estimatedEps()).isEqualByComparingTo("2.1");
        assertThat(earnings.surprisePercent()).isEqualByComparingTo("3.8095");
    }

    @Test
    void financialsWithMissingListsComeBackEmpty() {
        transport.then(ok("{\"data\":{\"income_statements\":null}}"));

        CompanyFinancials financials = marketData().financials("MSFT");

        assertThat(financials.incomeStatements()).isEmpty();
        assertThat(financials.balanceSheets()).isEmpty();
        assertThat(financials.cashFlows()).isEmpty();
        assertThat(financials.earnings()).isEmpty();
        assertThat(financials.latestIncomeStatement(Period.QUARTERLY)).isNull();
    }

    @Test
    void reportTypesAreReadLoosely() {
        assertThat(Period.of("Annual")).isEqualTo(Period.ANNUAL);
        assertThat(Period.of(" quarterly ")).isEqualTo(Period.QUARTERLY);
        assertThat(Period.of("ttm")).isEqualTo(Period.UNKNOWN);
        assertThat(Period.of(null)).isEqualTo(Period.UNKNOWN);
    }
}
