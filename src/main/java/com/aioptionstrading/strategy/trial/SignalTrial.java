package com.aioptionstrading.strategy.trial;

import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.evaluation.Candidate;
import com.aioptionstrading.strategy.evaluation.CandidateGenerator;
import com.aioptionstrading.strategy.evaluation.ChainSnapshot;
import com.aioptionstrading.strategy.evaluation.Holdings;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.aioptionstrading.strategy.evaluation.OptionQuote;
import com.aioptionstrading.strategy.evaluation.Outlook;
import com.aioptionstrading.strategy.evaluation.PortfolioContext;
import com.aioptionstrading.strategy.evaluation.RankingResult;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluation;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluator;
import com.aioptionstrading.strategy.evaluation.StrategyRanker;
import com.aioptionstrading.strategy.evaluation.StrategyType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Ranks one chain's candidates twice, once without a data provider's signals and once with them,
 * so the provider's effect on the choice can be seen and, once outcomes are recorded, measured.
 *
 * <p>Both arms use the same chain, candidates, evaluator and portfolio. The baseline knows nothing
 * about direction (UNCLEAR), assumes normal volatility, and models value with the chain's own
 * at-the-money IV at zero drift. The signal arm uses the provider's regime and, when it has one,
 * its outlook. So any difference comes from the signals alone. Evaluating never places an order.
 */
public final class SignalTrial {

    private final CandidateGenerator generator;
    private final StrategyEvaluator evaluator;
    private final StrategyRanker ranker;
    private final int baselineTargetDays;

    public SignalTrial(CandidateGenerator generator, StrategyEvaluator evaluator, StrategyRanker ranker,
            int baselineTargetDays) {
        this.generator = Objects.requireNonNull(generator, "generator");
        this.evaluator = Objects.requireNonNull(evaluator, "evaluator");
        this.ranker = Objects.requireNonNull(ranker, "ranker");
        this.baselineTargetDays = baselineTargetDays;
    }

    /**
     * @param signalRegime  the provider's read of direction and volatility
     * @param signalOutlook the provider's outlook, or null to model both arms with the baseline's
     * @param signalSource  the provider's name, recorded with the result
     * @param evidence      what the provider's read rests on
     * @throws IllegalStateException when the chain has no at-the-money IV and no signal outlook is given
     */
    public Comparison run(ChainSnapshot chain, Holdings holdings, PortfolioContext portfolio,
            MarketRegime signalRegime, Outlook signalOutlook, String signalSource, List<String> evidence) {
        Optional<Outlook> chainOutlook = atTheMoneyOutlook(chain);
        Outlook baselineOutlook = chainOutlook.or(() -> Optional.ofNullable(signalOutlook)).orElseThrow(
                () -> new IllegalStateException("No implied volatility to model " + chain.underlying() + " with"));
        Outlook withSignalsOutlook = signalOutlook != null ? signalOutlook : baselineOutlook;
        List<String> notes = new ArrayList<>();
        if (chainOutlook.isEmpty()) {
            notes.add("The chain has no at-the-money IV, so the baseline uses the provider's outlook too");
        }
        if (signalOutlook == null) {
            notes.add("The provider gave no outlook, so both arms model value the same way");
        }

        List<Candidate> candidates = generator.generate(chain, holdings);
        MarketRegime baselineRegime = new MarketRegime(MarketRegime.Direction.UNCLEAR, MarketRegime.Volatility.NORMAL);
        Arm baseline = arm(candidates, chain, baselineRegime, baselineOutlook, portfolio);
        Arm withSignals = arm(candidates, chain, signalRegime, withSignalsOutlook, portfolio);
        return new Comparison(chain.underlying(), chain.asOf(), signalSource, candidates.size(), baseline,
                withSignals, evidence, notes);
    }

    private Arm arm(List<Candidate> candidates, ChainSnapshot chain, MarketRegime regime, Outlook outlook,
            PortfolioContext portfolio) {
        List<StrategyEvaluation> evaluations = candidates.stream()
                .map(c -> evaluator.evaluate(c, chain.underlyingPrice(), outlook))
                .toList();
        return new Arm(regime, outlook, ranker.rank(evaluations, regime, portfolio));
    }

    /**
     * The mean IV of the call and put nearest the money, at the future expiry nearest the target
     * days among those that have a positive IV, so one expiry without IVs does not hide the rest.
     */
    Optional<Outlook> atTheMoneyOutlook(ChainSnapshot chain) {
        return chain.expirations().stream()
                .filter(e -> chain.daysToExpiry(e) > 0)
                .sorted(Comparator.comparingLong((LocalDate e) -> Math.abs(chain.daysToExpiry(e) - baselineTargetDays))
                        .thenComparing(Comparator.naturalOrder()))
                .map(e -> atTheMoneyIv(chain, e).map(iv -> new Outlook(0.0, iv,
                        "chain at-the-money IV, " + chain.daysToExpiry(e) + " days, zero drift")))
                .flatMap(Optional::stream)
                .findFirst();
    }

    private static Optional<Double> atTheMoneyIv(ChainSnapshot chain, LocalDate expiry) {
        List<Double> ivs = new ArrayList<>();
        for (OptionRight right : OptionRight.values()) {
            chain.options(expiry, right).stream()
                    .filter(q -> q.impliedVolatility() != null && q.impliedVolatility().signum() > 0)
                    .min(Comparator.comparing((OptionQuote q) -> q.strike().subtract(chain.underlyingPrice()).abs()))
                    .ifPresent(q -> ivs.add(q.impliedVolatility().doubleValue()));
        }
        return ivs.isEmpty() ? Optional.empty()
                : Optional.of(ivs.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
    }

    /** One arm's inputs and ranking. */
    public record Arm(MarketRegime regime, Outlook outlook, RankingResult ranking) {

        public Optional<StrategyType> choice() {
            return ranking.best().map(r -> r.evaluation().type());
        }
    }

    /**
     * Both arms for one chain. Record it with the trade decision so realized results can later be
     * compared between what the baseline would have picked and what was picked with the signals.
     */
    public record Comparison(String underlying, Instant asOf, String signalSource, int candidates, Arm baseline,
            Arm withSignals, List<String> evidence, List<String> notes) {

        public Comparison {
            evidence = List.copyOf(evidence);
            notes = List.copyOf(notes);
        }

        /** True when the signals changed the top choice, including from or to no trade. */
        public boolean choiceChanged() {
            Optional<RankingResult.Ranked> a = baseline.ranking().best();
            Optional<RankingResult.Ranked> b = withSignals.ranking().best();
            if (a.isEmpty() || b.isEmpty()) {
                return a.isPresent() != b.isPresent();
            }
            return !a.get().evaluation().candidate().equals(b.get().evaluation().candidate());
        }

        /** Strategy types ranked with the signals that the baseline rejected, or the reverse. */
        public List<StrategyType> typesRankedOnlyWithSignals() {
            return difference(withSignals, baseline);
        }

        public List<StrategyType> typesRankedOnlyInBaseline() {
            return difference(baseline, withSignals);
        }

        private static List<StrategyType> difference(Arm a, Arm b) {
            List<StrategyType> inB = b.ranking().ranked().stream().map(r -> r.evaluation().type()).distinct().toList();
            return a.ranking().ranked().stream().map(r -> r.evaluation().type()).distinct()
                    .filter(t -> !inB.contains(t)).toList();
        }

        /** The signal arm's best score less the baseline's, or null when either arm has no trade. */
        public BigDecimal bestScoreDifference() {
            Optional<RankingResult.Ranked> a = baseline.ranking().best();
            Optional<RankingResult.Ranked> b = withSignals.ranking().best();
            if (a.isEmpty() || b.isEmpty()) {
                return null;
            }
            return BigDecimal.valueOf(b.get().score() - a.get().score());
        }
    }
}
