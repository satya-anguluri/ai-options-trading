package com.aioptionstrading.paper.app;

import com.aioptionstrading.common.MarketTime;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.marketdata.unusualwhales.InputFreshness;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesStrategyInputs;
import com.aioptionstrading.paper.Candidate;
import com.aioptionstrading.paper.CandidateSource;
import com.aioptionstrading.paper.PaperPortfolioConfig;
import com.aioptionstrading.strategy.LegSide;
import com.aioptionstrading.strategy.evaluation.CandidateGenerator;
import com.aioptionstrading.strategy.evaluation.ChainSnapshot;
import com.aioptionstrading.strategy.evaluation.CostModel;
import com.aioptionstrading.strategy.evaluation.GenerationPolicy;
import com.aioptionstrading.strategy.evaluation.Holdings;
import com.aioptionstrading.strategy.evaluation.Leg;
import com.aioptionstrading.strategy.evaluation.LiquidityAssessment;
import com.aioptionstrading.strategy.evaluation.LiquidityPolicy;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import com.aioptionstrading.strategy.evaluation.Outlook;
import com.aioptionstrading.strategy.evaluation.PricingAssumptions;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluation;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluator;
import com.aioptionstrading.strategy.evaluation.StrategyRegistry;
import com.aioptionstrading.strategy.evaluation.StrategyType;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Trade ideas for paper trading from the platform's own strategy evaluation over Unusual Whales data.
 *
 * <p>For each ticker the market intelligence report marks executable, it loads the chain, IV and flow
 * and turns the Whales read of direction into one single long option, since paper trading buys single
 * long options only: a long call on a bullish read, a long put on a bearish one, and no idea on a
 * neutral or unclear read. The contract is the one the strategy generator picks for that type, in its
 * preferred expiry. When that costs more than one position may, it steps to the strike in the same
 * expiry and direction with the most delta that fits, down to {@code minAbsDelta}. The chosen contract
 * is evaluated for liquidity, and a failure is no idea. Stale prices and missing IV are no idea too.
 *
 * <p>The ranker's modeled value is not used as a gate. With the zero-drift outlook the Whales read
 * gives, every long call models below its cost and a long put models above it only because the drift
 * sits below the risk-free rate, so gating on it would trade puts and never calls for a reason that has
 * nothing to do with the signal. Whether the direction read earns money is what the paper record tests.
 *
 * <p>Inputs are read at most once per {@code refresh} per ticker, which bounds provider requests.
 */
public class StrategyCandidateSource implements CandidateSource {

    private static final Logger log = LoggerFactory.getLogger(StrategyCandidateSource.class);
    private static final BigDecimal MULTIPLIER = BigDecimal.valueOf(100);

    /**
     * @param maxTickers     the most tickers considered per run
     * @param refresh        how long one ticker's inputs are reused
     * @param maxChainPages  chain pages of 500 contracts to read per ticker
     * @param flowLookback   how far back flow counts toward direction
     * @param minAbsDelta    the least delta a cheaper substitute contract may have
     * @param commission     commission per contract, added to the cost of one contract
     */
    public record Settings(int maxTickers, Duration refresh, int maxChainPages, Duration flowLookback,
            BigDecimal minAbsDelta, BigDecimal commission) {

        public Settings {
            if (maxTickers < 1) {
                throw new IllegalArgumentException("maxTickers must be at least 1");
            }
            Objects.requireNonNull(refresh, "refresh");
            Objects.requireNonNull(flowLookback, "flowLookback");
            Objects.requireNonNull(minAbsDelta, "minAbsDelta");
            Objects.requireNonNull(commission, "commission");
        }
    }

    /** One ticker's latest look, kept so a status call can show why there was or was not an idea. */
    public record Look(String ticker, Instant at, String outcome) {
    }

    private final Supplier<List<String>> tickers;
    private final UnusualWhalesStrategyInputs inputs;
    private final StrategyRegistry registry;
    private final Settings settings;
    private final Clock clock;
    private final Function<String, Optional<BigDecimal>> equity;
    private final Map<String, Loaded> loaded = new HashMap<>();
    private final Map<String, Look> looks = new java.util.LinkedHashMap<>();

    public StrategyCandidateSource(Supplier<List<String>> tickers, UnusualWhalesStrategyInputs inputs,
            StrategyRegistry registry, Settings settings, Clock clock) {
        this(tickers, inputs, registry, settings, id -> Optional.empty(), clock);
    }

    /**
     * @param equity a portfolio's current equity by its id, so a contract is picked against the same
     *               budget the engine sizes the order with; empty means its starting cash
     */
    public StrategyCandidateSource(Supplier<List<String>> tickers, UnusualWhalesStrategyInputs inputs,
            StrategyRegistry registry, Settings settings, Function<String, Optional<BigDecimal>> equity, Clock clock) {
        this.equity = Objects.requireNonNull(equity, "equity");
        this.tickers = Objects.requireNonNull(tickers, "tickers");
        this.inputs = Objects.requireNonNull(inputs, "inputs");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public List<Candidate> candidates(PaperPortfolioConfig portfolio, Instant now) {
        BigDecimal budget = sizingCapital(portfolio).multiply(portfolio.riskPerPosition());
        List<Candidate> out = new ArrayList<>();
        for (String ticker : tickers.get().stream().limit(settings.maxTickers()).toList()) {
            try {
                idea(ticker, budget, now).ifPresent(out::add);
            } catch (RuntimeException e) {
                look(ticker, now, "no idea: " + e.getMessage());
                log.warn("No paper idea for {}: {}", ticker, e.getMessage());
            }
        }
        return out;
    }

    /** What the engine sizes a position against: current equity, capped at starting cash unless reinvesting. */
    BigDecimal sizingCapital(PaperPortfolioConfig portfolio) {
        BigDecimal now = equity.apply(portfolio.id()).orElse(portfolio.startingCash());
        return portfolio.reinvest() ? now : now.min(portfolio.startingCash());
    }

    /** The latest look at each ticker, newest last. */
    public synchronized List<Look> looks() {
        return List.copyOf(looks.values());
    }

    Optional<Candidate> idea(String ticker, BigDecimal budget, Instant now) {
        UnusualWhalesStrategyInputs.Inputs in = load(ticker, now);
        if (!in.fresh()) {
            return none(ticker, now, "the price is stale: " + String.join("; ", in.stale()));
        }
        ChainSnapshot chain = in.chain().chain();
        MarketRegime regime = in.signals().regime();
        StrategyType wanted = switch (regime.direction()) {
            case BULLISH -> StrategyType.LONG_CALL;
            case BEARISH -> StrategyType.LONG_PUT;
            default -> null;
        };
        if (wanted == null) {
            return none(ticker, now, "direction is " + regime.direction().name().toLowerCase());
        }
        Outlook outlook = in.signals().outlook() != null ? in.signals().outlook() : atTheMoney(chain).orElse(null);
        if (outlook == null) {
            return none(ticker, now, "no implied volatility to price it with");
        }
        LocalDate today = MarketTime.today(clock);
        StrategyEvaluator evaluator = new StrategyEvaluator(registry, PricingAssumptions.of(today),
                LiquidityPolicy.defaults(), CostModel.defaults());
        List<com.aioptionstrading.strategy.evaluation.Candidate> generated = new CandidateGenerator(
                GenerationPolicy.defaults(), PricingAssumptions.of(today))
                .generate(chain, Holdings.cashOnly(BigDecimal.ZERO));
        Optional<com.aioptionstrading.strategy.evaluation.Candidate> generatedLong = generated.stream()
                .filter(c -> c.type() == wanted && c.legs().size() == 1).findFirst();
        if (generatedLong.isEmpty()) {
            return none(ticker, now, "no " + label(wanted) + " in the " + GenerationPolicy.defaults().minDays() + " to "
                    + GenerationPolicy.defaults().maxDays() + " day range");
        }
        OptionQuote ranked = generatedLong.get().legs().get(0).option();
        OptionQuote chosen = affordable(chain, ranked, budget).orElse(null);
        if (chosen == null) {
            return none(ticker, now, "no " + label(wanted) + " in " + ranked.expiration() + " costs "
                    + budget.toPlainString() + " or less with enough delta");
        }
        StrategyEvaluation evaluation = evaluator.evaluate(new com.aioptionstrading.strategy.evaluation.Candidate(
                wanted, ticker, List.of(Leg.option(chosen, LegSide.BUY, 1)), label(wanted)), chain.underlyingPrice(),
                outlook);
        if (evaluation.liquidity().status() == LiquidityAssessment.Status.FAIL) {
            return none(ticker, now, chosen.symbol().compact() + " fails liquidity: "
                    + String.join("; ", evaluation.liquidity().issues()));
        }
        String why = label(wanted) + " on a " + regime.direction().name().toLowerCase() + " Whales read, "
                + chain.daysToExpiry(chosen.expiration()) + " days" + (chosen == ranked ? "" : ", cheaper strike to fit");
        look(ticker, now, "idea: buy " + chosen.symbol().compact() + " (" + why + ")");
        // A Greek the provider left out comes from the evaluation's model, per share, rather than
        // reading as zero exposure to the risk checks.
        BigDecimal delta = chosen.delta() != null ? chosen.delta() : perShare(evaluation.greeks().delta());
        BigDecimal vega = chosen.vega() != null ? chosen.vega() : perShare(evaluation.greeks().vega());
        return Optional.of(new Candidate(chosen.symbol().compact(), ticker, null, ticker, chosen.symbol(), 1,
                delta, vega, evaluation.liquidity().status() == LiquidityAssessment.Status.PASS,
                why));
    }

    /** The ranked contract if it fits, otherwise the same expiry and side's highest-delta one that does. */
    Optional<OptionQuote> affordable(ChainSnapshot chain, OptionQuote ranked, BigDecimal budget) {
        if (cost(ranked).compareTo(budget) <= 0) {
            return Optional.of(ranked);
        }
        OptionRight right = ranked.right();
        return chain.options(ranked.expiration(), right).stream()
                .filter(q -> q.delta() != null && q.ask().signum() > 0 && q.bid().signum() > 0)
                .filter(q -> q.delta().abs().compareTo(settings.minAbsDelta()) >= 0)
                .filter(q -> q.delta().abs().compareTo(ranked.delta() == null ? BigDecimal.ONE : ranked.delta().abs()) <= 0)
                .filter(q -> cost(q).compareTo(budget) <= 0)
                .max(Comparator.comparing((OptionQuote q) -> q.delta().abs()));
    }

    private static BigDecimal perShare(BigDecimal perContract) {
        return perContract == null ? null : perContract.divide(MULTIPLIER, 6, java.math.RoundingMode.HALF_EVEN);
    }

    private BigDecimal cost(OptionQuote q) {
        return q.ask().multiply(MULTIPLIER).add(settings.commission());
    }

    private synchronized UnusualWhalesStrategyInputs.Inputs load(String ticker, Instant now) {
        Loaded l = loaded.get(ticker);
        if (l != null && l.at().plus(settings.refresh()).isAfter(now) && priceStillFresh(l.inputs(), now)) {
            return l.inputs();
        }
        UnusualWhalesStrategyInputs.Inputs fresh = inputs.load(ticker, settings.maxChainPages(), settings.flowLookback());
        loaded.put(ticker, new Loaded(now, fresh));
        return fresh;
    }

    /**
     * A cached read is reused only while its price is still within the strategy inputs' freshness
     * limit. The verdict stored with the read was made when it was loaded, and the price keeps aging.
     */
    private static boolean priceStillFresh(UnusualWhalesStrategyInputs.Inputs inputs, Instant now) {
        return inputs.fresh() && inputs.price() != null
                && !inputs.price().isStaleAt(now, InputFreshness.defaults().maxPriceAge());
    }

    private Optional<Candidate> none(String ticker, Instant now, String why) {
        look(ticker, now, "no idea: " + why);
        return Optional.empty();
    }

    private synchronized void look(String ticker, Instant now, String outcome) {
        looks.remove(ticker);
        looks.put(ticker, new Look(ticker, now, outcome));
        while (looks.size() > 50) {
            looks.remove(looks.keySet().iterator().next());
        }
    }

    private static String label(StrategyType type) {
        return type == StrategyType.LONG_CALL ? "long call" : "long put";
    }

    /** The mean IV of the call and put nearest the money at the nearest future expiry that has both. */
    static Optional<Outlook> atTheMoney(ChainSnapshot chain) {
        for (LocalDate e : chain.expirations()) {
            if (chain.daysToExpiry(e) <= 0) {
                continue;
            }
            List<Double> ivs = new ArrayList<>();
            for (OptionRight right : OptionRight.values()) {
                chain.options(e, right).stream()
                        .filter(q -> q.impliedVolatility() != null && q.impliedVolatility().signum() > 0)
                        .min(Comparator.comparing((OptionQuote q) -> q.strike().subtract(chain.underlyingPrice()).abs()))
                        .ifPresent(q -> ivs.add(q.impliedVolatility().doubleValue()));
            }
            if (!ivs.isEmpty()) {
                double iv = ivs.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
                return Optional.of(new Outlook(0.0, iv, "chain at-the-money IV, zero drift"));
            }
        }
        return Optional.empty();
    }

    private record Loaded(Instant at, UnusualWhalesStrategyInputs.Inputs inputs) {
    }
}
