package com.aioptionstrading.market;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A point-in-time quote for an instrument or option contract, as received from a named source.
 * {@code asOf} is the provider's time for the data; {@code capturedAt} is when this platform
 * stored it. Keeping both lets decisions be replayed exactly and stale data be detected.
 */
@Entity
@Table(name = "market_snapshots")
public class MarketSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "instrument_id", nullable = false)
    private Long instrumentId;

    @Column(name = "option_contract_id")
    private Long optionContractId;

    @Column(nullable = false, length = 40)
    private String source;

    @Column(name = "as_of", nullable = false)
    private Instant asOf;

    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    @Column(name = "bid_price", precision = 19, scale = 4)
    private BigDecimal bid;

    @Column(name = "ask_price", precision = 19, scale = 4)
    private BigDecimal ask;

    @Column(name = "last_price", precision = 19, scale = 4)
    private BigDecimal last;

    @Column(name = "underlying_price", precision = 19, scale = 4)
    private BigDecimal underlyingPrice;

    @Column(name = "implied_volatility", precision = 12, scale = 6)
    private BigDecimal impliedVolatility;

    @Column(precision = 12, scale = 6)
    private BigDecimal delta;

    @Column(precision = 12, scale = 6)
    private BigDecimal gamma;

    @Column(precision = 12, scale = 6)
    private BigDecimal theta;

    @Column(precision = 12, scale = 6)
    private BigDecimal vega;

    private Long volume;

    @Column(name = "open_interest")
    private Long openInterest;

    protected MarketSnapshot() {
    }

    public MarketSnapshot(Long instrumentId, Long optionContractId, String source, Instant asOf, Instant capturedAt) {
        this.instrumentId = Objects.requireNonNull(instrumentId, "instrumentId");
        this.optionContractId = optionContractId;
        this.source = Objects.requireNonNull(source, "source");
        this.asOf = Objects.requireNonNull(asOf, "asOf");
        this.capturedAt = Objects.requireNonNull(capturedAt, "capturedAt");
    }

    public MarketSnapshot withQuote(BigDecimal bid, BigDecimal ask, BigDecimal last) {
        this.bid = bid;
        this.ask = ask;
        this.last = last;
        return this;
    }

    public MarketSnapshot withGreeks(BigDecimal impliedVolatility, BigDecimal delta, BigDecimal gamma,
            BigDecimal theta, BigDecimal vega) {
        this.impliedVolatility = impliedVolatility;
        this.delta = delta;
        this.gamma = gamma;
        this.theta = theta;
        this.vega = vega;
        return this;
    }

    public MarketSnapshot withActivity(BigDecimal underlyingPrice, Long volume, Long openInterest) {
        this.underlyingPrice = underlyingPrice;
        this.volume = volume;
        this.openInterest = openInterest;
        return this;
    }

    /** True if the provider's data is older than {@code maxAgeSeconds} at {@code now}. */
    public boolean isStale(Instant now, long maxAgeSeconds) {
        return asOf.plusSeconds(maxAgeSeconds).isBefore(now);
    }

    public Long getId() {
        return id;
    }

    public Long getInstrumentId() {
        return instrumentId;
    }

    public Long getOptionContractId() {
        return optionContractId;
    }

    public String getSource() {
        return source;
    }

    public Instant getAsOf() {
        return asOf;
    }

    public Instant getCapturedAt() {
        return capturedAt;
    }

    public BigDecimal getBid() {
        return bid;
    }

    public BigDecimal getAsk() {
        return ask;
    }

    public BigDecimal getLast() {
        return last;
    }

    public BigDecimal getDelta() {
        return delta;
    }
}
