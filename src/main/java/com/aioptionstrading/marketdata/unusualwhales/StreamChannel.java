package com.aioptionstrading.marketdata.unusualwhales;

import static com.aioptionstrading.marketdata.unusualwhales.UwJson.date;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.decimal;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.instant;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.strings;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.text;
import static com.aioptionstrading.marketdata.unusualwhales.UwJson.whole;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.market.OccSymbol;
import com.aioptionstrading.marketdata.DataProvenance;
import com.aioptionstrading.marketdata.FlowAlert;
import com.aioptionstrading.marketdata.GreekExposure;
import com.aioptionstrading.marketdata.ImpliedVolatilityPoint;
import com.aioptionstrading.marketdata.MarketTidePoint;
import com.aioptionstrading.marketdata.NewsHeadline;
import com.aioptionstrading.marketdata.OptionTrade;
import com.aioptionstrading.marketdata.StrikeExposure;
import com.aioptionstrading.marketdata.TickerExposure;
import com.aioptionstrading.marketdata.UnderlyingQuote;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * A websocket channel and how its messages become the platform's market data records, so a
 * listener receives an {@link UnderlyingQuote} or {@link OptionTrade} instead of raw JSON.
 * Subscribe with {@link UnusualWhalesStream#subscribe(StreamChannel, String, java.util.function.Consumer)}.
 *
 * <p>Each record is dated by the time in the message itself; a message whose required fields are
 * missing is counted by the stream and not delivered.
 *
 * @param name      the provider's channel name
 * @param perTicker whether the channel can be joined for one ticker, as {@code name:TICKER}
 * @param reader    turns a message into a record, or null when it cannot be read
 */
public record StreamChannel<T>(String name, boolean perTicker,
        Function<UnusualWhalesStream.Message, T> reader) {

    /** Last trade price and session volume. */
    public static final StreamChannel<UnderlyingQuote> PRICE = new StreamChannel<>("price", true,
            StreamChannel::price);
    /** Every reported option trade; the all-tickers channel is very busy, so prefer one ticker. */
    public static final StreamChannel<OptionTrade> OPTION_TRADES = new StreamChannel<>("option_trades", true,
            StreamChannel::optionTrade);
    /** Unusual activity alerts across the market. */
    public static final StreamChannel<FlowAlert> FLOW_ALERTS = new StreamChannel<>("flow-alerts", false,
            message -> UnusualWhalesMarketData.flowAlert(message.payload(), true,
                    at -> provenance(message, at)));
    /** A ticker's total Greek exposure. */
    public static final StreamChannel<TickerExposure> GEX = new StreamChannel<>("gex", true,
            StreamChannel::tickerExposure);
    /** Greek exposure by strike, calls and puts kept apart. */
    public static final StreamChannel<StrikeExposure> GEX_BY_STRIKE = new StreamChannel<>("gex_strike", true,
            StreamChannel::strikeExposure);
    /** IV and expected move at fixed horizons, one message per horizon. */
    public static final StreamChannel<ImpliedVolatilityPoint> INTERPOLATED_IV =
            new StreamChannel<>("interpolated_iv", true, StreamChannel::impliedVolatility);
    /** Net call and put premium across the market. */
    public static final StreamChannel<MarketTidePoint> MARKET_TIDE = new StreamChannel<>("market_tide", false,
            StreamChannel::marketTide);
    /** Headlines as they are published. */
    public static final StreamChannel<NewsHeadline> NEWS = new StreamChannel<>("news", false,
            StreamChannel::news);

    /** Every channel with a reader, for documentation and tests. */
    public static final List<StreamChannel<?>> ALL = List.of(PRICE, OPTION_TRADES, FLOW_ALERTS, GEX,
            GEX_BY_STRIKE, INTERPOLATED_IV, MARKET_TIDE, NEWS);

    /**
     * The channel to join: the whole channel when {@code ticker} is null, otherwise its one-ticker form.
     *
     * @throws IllegalArgumentException when the channel has no one-ticker form or the ticker is not one
     */
    public String forTicker(String ticker) {
        if (ticker == null) {
            return name;
        }
        if (!perTicker) {
            throw new IllegalArgumentException("The " + name + " channel cannot be joined for one ticker");
        }
        return name + ":" + UnusualWhalesClient.ticker(ticker);
    }

    /** The record for a message, or null when its required fields are missing. */
    public T read(UnusualWhalesStream.Message message) {
        if (message.payload() == null || !message.payload().isObject()) {
            return null;
        }
        return reader.apply(message);
    }

    private static UnderlyingQuote price(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        String ticker = tickerOf(message, row, "ticker");
        BigDecimal close = decimal(row, "close");
        if (ticker == null || close == null || close.signum() <= 0) {
            return null;
        }
        return new UnderlyingQuote(ticker, close, null, null, null, null, whole(row, "vol"), null,
                provenance(message, instant(row, "time")));
    }

    private static OptionTrade optionTrade(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        OccSymbol contract = UnusualWhalesMarketData.occ(text(row, "option_symbol"));
        if (contract == null) {
            return null;
        }
        String underlying = tickerOf(message, row, "underlying_symbol");
        return new OptionTrade(text(row, "id"), underlying != null ? underlying : contract.root(), contract,
                decimal(row, "price"), whole(row, "size"), decimal(row, "premium"), side(strings(row, "tags")),
                decimal(row, "nbbo_bid"), decimal(row, "nbbo_ask"), decimal(row, "underlying_price"),
                decimal(row, "implied_volatility"), decimal(row, "delta"), whole(row, "open_interest"),
                whole(row, "volume"), text(row, "exchange"), provenance(message, instant(row, "executed_at")));
    }

    static OptionTrade.Side side(List<String> tags) {
        for (String tag : tags) {
            switch (tag.toLowerCase(Locale.ROOT)) {
                case "ask_side":
                    return OptionTrade.Side.ASK;
                case "bid_side":
                    return OptionTrade.Side.BID;
                case "mid_side":
                    return OptionTrade.Side.MID;
                case "no_side":
                    return OptionTrade.Side.NO_SIDE;
                default:
                    break;
            }
        }
        return OptionTrade.Side.UNKNOWN;
    }

    private static TickerExposure tickerExposure(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        String ticker = tickerOf(message, row, "ticker");
        if (ticker == null) {
            return null;
        }
        return new TickerExposure(ticker, decimal(row, "price"), measure(row, "gamma"), measure(row, "delta"),
                measure(row, "charm"), measure(row, "vanna"), provenance(message, instant(row, "timestamp")));
    }

    private static TickerExposure.Measure measure(JsonNode row, String greek) {
        String prefix = greek + "_per_one_percent_move_";
        return new TickerExposure.Measure(decimal(row, prefix + "oi"), decimal(row, prefix + "vol"),
                decimal(row, prefix + "dir"));
    }

    private static StrikeExposure strikeExposure(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        String ticker = tickerOf(message, row, "ticker");
        BigDecimal strike = decimal(row, "strike");
        if (ticker == null || strike == null) {
            return null;
        }
        return new StrikeExposure(ticker, strike, decimal(row, "price"), exposure(row, "gamma"),
                exposure(row, "delta"), exposure(row, "charm"), exposure(row, "vanna"),
                provenance(message, instant(row, "timestamp")));
    }

    /** The stream names side-split exposure {@code _ask_vol} and {@code _bid_vol}, unlike REST. */
    private static GreekExposure exposure(JsonNode row, String greek) {
        return new GreekExposure(decimal(row, "call_" + greek + "_oi"), decimal(row, "put_" + greek + "_oi"),
                decimal(row, "call_" + greek + "_vol"), decimal(row, "put_" + greek + "_vol"),
                decimal(row, "call_" + greek + "_ask_vol"), decimal(row, "call_" + greek + "_bid_vol"),
                decimal(row, "put_" + greek + "_ask_vol"), decimal(row, "put_" + greek + "_bid_vol"));
    }

    /**
     * Dated by when it arrived when its trading date is that day in New York, because the
     * channel updates intraday and the message carries only a date; otherwise by that date's close.
     */
    private static ImpliedVolatilityPoint impliedVolatility(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        String ticker = tickerOf(message, row, "ticker");
        LocalDate tradingDate = date(row, "date");
        Long days = whole(row, "days");
        if (ticker == null || tradingDate == null || days == null) {
            return null;
        }
        Instant received = message.provenance().receivedAt();
        Instant asOf = tradingDate.equals(received.atZone(MarketTime.ZONE).toLocalDate()) ? received
                : UnusualWhalesMarketData.endOfDay(tradingDate);
        return new ImpliedVolatilityPoint(ticker, tradingDate, days.intValue(), decimal(row, "volatility"),
                decimal(row, "implied_move_perc"), null, provenance(message, asOf));
    }

    private static MarketTidePoint marketTide(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        Instant at = instant(row, "timestamp");
        if (at == null) {
            return null;
        }
        return new MarketTidePoint(decimal(row, "net_call_premium"), decimal(row, "net_put_premium"),
                whole(row, "net_volume"), provenance(message, at));
    }

    private static NewsHeadline news(UnusualWhalesStream.Message message) {
        JsonNode row = message.payload();
        String headline = text(row, "headline");
        if (headline == null) {
            return null;
        }
        return new NewsHeadline(headline, text(row, "source"), strings(row, "tickers"), false, null,
                provenance(message, instant(row, "timestamp")));
    }

    /** The payload's ticker, or the one in a {@code channel:TICKER} name. */
    private static String tickerOf(UnusualWhalesStream.Message message, JsonNode row, String field) {
        String ticker = text(row, field);
        if (ticker == null) {
            int colon = message.channel().indexOf(':');
            ticker = colon < 0 ? null : message.channel().substring(colon + 1);
        }
        return ticker == null || ticker.isBlank() ? null : ticker.trim().toUpperCase(Locale.ROOT);
    }

    private static DataProvenance provenance(UnusualWhalesStream.Message message, Instant asOf) {
        DataProvenance received = message.provenance();
        return new DataProvenance(received.provider(), received.endpoint(), asOf, received.receivedAt());
    }
}
