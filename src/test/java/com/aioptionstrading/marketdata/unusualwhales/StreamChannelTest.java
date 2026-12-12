package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwTestSupport.fixture;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.MarketTidePoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionTrade;
import com.aioptionstrading.marketdata.StrikeExposure;
import com.aioptionstrading.marketdata.TickerExposure;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class StreamChannelTest {

    private static final Instant RECEIVED = Instant.parse("2026-08-20T15:00:00Z");

    private static UnusualWhalesStream.Message message(String fixture) {
        return message(fixture, RECEIVED);
    }

    private static UnusualWhalesStream.Message message(String fixture, Instant received) {
        try {
            JsonNode frame = UwTestSupport.JSON.readTree(fixture(fixture));
            String channel = frame.get(0).asText();
            return new UnusualWhalesStream.Message(channel, frame.get(1),
                    new DataProvenance(UnusualWhalesClient.PROVIDER, "socket:" + channel, null, received));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static UnusualWhalesStream.Message raw(String channel, String payload) {
        try {
            return new UnusualWhalesStream.Message(channel, UwTestSupport.JSON.readTree(payload),
                    new DataProvenance(UnusualWhalesClient.PROVIDER, "socket:" + channel, null, RECEIVED));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void priceBecomesAQuoteDatedByItsTradeTime() {
        UnderlyingQuote quote = StreamChannel.PRICE.read(message("socket-price.json"));

        assertThat(quote.ticker()).isEqualTo("SPY");
        assertThat(quote.last()).isEqualByComparingTo("562.82");
        assertThat(quote.totalVolume()).isEqualTo(6015555L);
        assertThat(quote.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1726670327692L));
        assertThat(quote.provenance().receivedAt()).isEqualTo(RECEIVED);
        assertThat(quote.provenance().endpoint()).isEqualTo("socket:price:SPY");
    }

    @Test
    void optionTradeKeepsTheContractQuoteSideAndGreeks() {
        OptionTrade trade = StreamChannel.OPTION_TRADES.read(message("socket-option-trade.json"));

        assertThat(trade.id()).isEqualTo("6be96098-1e54-4397-9166-46bf4a7636a3");
        assertThat(trade.underlying()).isEqualTo("TSLA");
        assertThat(trade.contract().right()).isEqualTo(OptionRight.CALL);
        assertThat(trade.contract().strike()).isEqualByComparingTo("355");
        assertThat(trade.contract().expiration()).isEqualTo(LocalDate.of(2025, 5, 16));
        assertThat(trade.price()).isEqualByComparingTo("0.07");
        assertThat(trade.size()).isEqualTo(1L);
        assertThat(trade.premium()).isEqualByComparingTo("7.00");
        assertThat(trade.side()).isEqualTo(OptionTrade.Side.BID);
        assertThat(trade.bid()).isEqualByComparingTo("0.07");
        assertThat(trade.ask()).isEqualByComparingTo("0.08");
        assertThat(trade.underlyingPrice()).isEqualByComparingTo("347.17");
        assertThat(trade.impliedVolatility()).isEqualByComparingTo("0.0478858048818649");
        assertThat(trade.openInterest()).isEqualTo(30726L);
        assertThat(trade.exchange()).isEqualTo("GMNI");
        assertThat(trade.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1747419592926L));
    }

    @Test
    void tradeSideComesFromTheTags() {
        assertThat(StreamChannel.side(List.of("ask_side", "bullish"))).isEqualTo(OptionTrade.Side.ASK);
        assertThat(StreamChannel.side(List.of("mid_side"))).isEqualTo(OptionTrade.Side.MID);
        assertThat(StreamChannel.side(List.of("no_side"))).isEqualTo(OptionTrade.Side.NO_SIDE);
        assertThat(StreamChannel.side(List.of("etf"))).isEqualTo(OptionTrade.Side.UNKNOWN);
    }

    @Test
    void flowAlertMatchesTheRestMapping() {
        FlowAlert alert = StreamChannel.FLOW_ALERTS.read(message("socket-flow-alert.json"));

        assertThat(alert.key()).isEqualTo("29ed5829-e4ce-4934-876b-51985d2f9b70");
        assertThat(alert.ticker()).isEqualTo("DIA");
        assertThat(alert.premium()).isEqualByComparingTo("36466");
        assertThat(alert.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1726670212748L));
        assertThat(alert.provenance().receivedAt()).isEqualTo(RECEIVED);
    }

    @Test
    void gexBecomesTickerTotalsWithNoDirectionalDelta() {
        TickerExposure gex = StreamChannel.GEX.read(message("socket-gex.json"));

        assertThat(gex.ticker()).isEqualTo("SPY");
        assertThat(gex.spotPrice()).isEqualByComparingTo("593.06");
        assertThat(gex.gamma().byOpenInterest()).isEqualByComparingTo("6933079028.42363");
        assertThat(gex.gamma().byVolume()).isEqualByComparingTo("54225020324.8619");
        assertThat(gex.gamma().directional()).isEqualByComparingTo("-3968091604.196186");
        assertThat(gex.delta().directional()).isNull();
        assertThat(gex.charm().byOpenInterest()).isEqualByComparingTo("-8957974017052.59");
        assertThat(gex.vanna().directional()).isEqualByComparingTo("-23378268.90257067");
        assertThat(gex.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1747419602000L));
    }

    @Test
    void gexByStrikeReadsTheStreamsSideSplitNames() {
        StrikeExposure strike = StreamChannel.GEX_BY_STRIKE.read(message("socket-gex-strike.json"));

        assertThat(strike.ticker()).isEqualTo("SPY");
        assertThat(strike.strike()).isEqualByComparingTo("590");
        assertThat(strike.spotPrice()).isEqualByComparingTo("593.06");
        assertThat(strike.gamma().byOpenInterest()).isEqualByComparingTo("40000.25");
        assertThat(strike.gamma().callAsk()).isEqualByComparingTo("-900");
        assertThat(strike.gamma().putBid()).isEqualByComparingTo("-250");
        assertThat(strike.delta().byVolume()).isEqualByComparingTo("20000");
        assertThat(strike.delta().callAsk()).isNull();
        assertThat(strike.provenance().asOf()).isEqualTo(Instant.ofEpochMilli(1747419602000L));
    }

    @Test
    void todaysInterpolatedIvIsDatedByArrivalAndAnEarlierDayByItsClose() {
        ImpliedVolatilityPoint today = StreamChannel.INTERPOLATED_IV.read(message("socket-interpolated-iv.json"));

        assertThat(today.ticker()).isEqualTo("AAPL");
        assertThat(today.tradingDate()).isEqualTo(LocalDate.of(2026, 8, 20));
        assertThat(today.days()).isEqualTo(30);
        assertThat(today.impliedVolatility()).isEqualByComparingTo("0.299");
        assertThat(today.impliedMove()).isEqualByComparingTo("0.058");
        assertThat(today.percentile()).isNull();
        assertThat(today.provenance().asOf()).isEqualTo(RECEIVED);

        ImpliedVolatilityPoint later = StreamChannel.INTERPOLATED_IV.read(
                message("socket-interpolated-iv.json", Instant.parse("2026-08-21T15:00:00Z")));
        assertThat(later.provenance().asOf()).isEqualTo(Instant.parse("2026-08-20T20:00:00Z"));
    }

    @Test
    void marketTideAndNewsAreDatedByTheirTimestamps() {
        MarketTidePoint tide = StreamChannel.MARKET_TIDE.read(message("socket-market-tide.json"));
        assertThat(tide.netCallPremium()).isEqualByComparingTo("488078");
        assertThat(tide.netPutPremium()).isEqualByComparingTo("-218102");
        assertThat(tide.netVolume()).isEqualTo(991L);
        assertThat(tide.provenance().asOf()).isEqualTo(Instant.parse("2026-04-27T14:27:54Z"));

        NewsHeadline news = StreamChannel.NEWS.read(message("socket-news.json"));
        assertThat(news.headline()).startsWith("US Energy Secretary");
        assertThat(news.source()).isEqualTo("social-media");
        assertThat(news.tickers()).isEmpty();
        assertThat(news.provenance().asOf()).isEqualTo(Instant.parse("2025-06-11T21:40:56Z"));
    }

    @Test
    void messagesMissingRequiredFieldsReadAsNothing() {
        assertThat(StreamChannel.PRICE.read(raw("price:SPY", "{\"ticker\":\"SPY\"}"))).isNull();
        assertThat(StreamChannel.PRICE.read(raw("price:SPY", "{\"ticker\":\"SPY\",\"close\":\"0\"}"))).isNull();
        assertThat(StreamChannel.OPTION_TRADES.read(raw("option_trades", "{\"option_symbol\":\"nonsense\"}")))
                .isNull();
        assertThat(StreamChannel.OPTION_TRADES.read(
                raw("option_trades", "{\"option_symbol\":\"TSLA251316C00355000\"}"))).isNull();
        assertThat(StreamChannel.FLOW_ALERTS.read(
                raw("flow-alerts", "{\"option_chain\":\"TSLA250231C00355000\"}"))).isNull();
        assertThat(StreamChannel.GEX_BY_STRIKE.read(raw("gex_strike:SPY", "{\"ticker\":\"SPY\"}"))).isNull();
        assertThat(StreamChannel.INTERPOLATED_IV.read(raw("interpolated_iv:AAPL", "{\"date\":\"2026-08-20\"}")))
                .isNull();
        assertThat(StreamChannel.MARKET_TIDE.read(raw("market_tide", "{\"net_volume\":1}"))).isNull();
        assertThat(StreamChannel.NEWS.read(raw("news", "{\"source\":\"x\"}"))).isNull();
        assertThat(StreamChannel.NEWS.read(raw("news", "[]"))).isNull();
    }

    @Test
    void aTickerFromTheChannelNameFillsInWhenThePayloadLeavesItOut() {
        UnderlyingQuote quote = StreamChannel.PRICE.read(raw("price:qqq", "{\"close\":\"480.5\",\"time\":1}"));

        assertThat(quote.ticker()).isEqualTo("QQQ");
    }

    @Test
    void channelNamesForOneTickerOrAll() {
        assertThat(StreamChannel.PRICE.forTicker("spy")).isEqualTo("price:SPY");
        assertThat(StreamChannel.GEX_BY_STRIKE.forTicker(null)).isEqualTo("gex_strike");
        assertThat(StreamChannel.ALL).hasSize(8);
        assertThatThrownBy(() -> StreamChannel.NEWS.forTicker("SPY")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> StreamChannel.PRICE.forTicker("SPY\",\"msg_type\":\"leave"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
