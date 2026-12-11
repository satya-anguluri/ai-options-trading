package com.aioptionstrading.risk;

import static com.aioptionstrading.strategy.evaluation.TestChains.get;
import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.decision.DecisionType;
import com.aioptionstrading.market.OptionRight;
import com.aioptionstrading.strategy.evaluation.CandidateGenerator;
import com.aioptionstrading.strategy.evaluation.ChainSnapshot;
import com.aioptionstrading.strategy.evaluation.CostModel;
import com.aioptionstrading.strategy.evaluation.GenerationPolicy;
import com.aioptionstrading.strategy.evaluation.Holdings;
import com.aioptionstrading.strategy.evaluation.Leg;
import com.aioptionstrading.strategy.evaluation.LiquidityPolicy;
import com.aioptionstrading.strategy.evaluation.MarketRegime;
import com.aioptionstrading.strategy.evaluation.Outlook;
import com.aioptionstrading.strategy.evaluation.PortfolioContext;
import com.aioptionstrading.strategy.evaluation.RankingResult;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluation;
import com.aioptionstrading.strategy.evaluation.StrategyEvaluator;
import com.aioptionstrading.strategy.evaluation.StrategyRanker;
import com.aioptionstrading.strategy.evaluation.StrategyRegistry;
import com.aioptionstrading.strategy.evaluation.StrategyType;
import com.aioptionstrading.strategy.evaluation.TestChains;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StressAndAllocationTest {

    private static final Instant NOW = Instant.parse("2027-01-04T15:00:00Z");
    private final ChainSnapshot chain = TestChains.standard();
    private final StressTester stress = new StressTester(TestChains.PRICING);

    @Test
    void definedRiskSpreadNeverLosesMoreThanItsWidthLessCredit() {
        List<Leg> spread = List.of(TestChains.sell(get(chain, 45, OptionRight.PUT, 95)),
                TestChains.buy(get(chain, 45, OptionRight.PUT, 90)));
        StressTester.StressResult r = stress.test(spread, chain.underlyingPrice());
        double credit = (get(chain, 45, OptionRight.PUT, 95).mid().doubleValue()
                - get(chain, 45, OptionRight.PUT, 90).mid().doubleValue()) * 100;
        assertThat(r.worstLoss().doubleValue()).isPositive().isLessThanOrEqualTo(500 - credit + 0.01);
        assertThat(r.worstScenario().priceShock()).isNegative();
        assertThat(r.assignmentCash()).isEqualByComparingTo("500");
        assertThat(r.results()).hasSize(StressTester.standardScenarios().size());
    }

    @Test
    void shortStraddleStressLossDwarfsItsCredit() {
        List<Leg> straddle = List.of(TestChains.sell(get(chain, 45, OptionRight.CALL, 100)),
                TestChains.sell(get(chain, 45, OptionRight.PUT, 100)));
        StressTester.StressResult r = stress.test(straddle, chain.underlyingPrice());
        assertThat(r.worstLoss()).isGreaterThan(new BigDecimal("2000"));
        assertThat(r.assignmentCash()).isEqualByComparingTo("10000");
    }

    @Test
    void allocatorSizesThroughGuardianAndKeepsCash() {
        StrategyRegistry registry = StrategyRegistry.defaults();
        StrategyEvaluator evaluator = new StrategyEvaluator(registry, TestChains.PRICING, LiquidityPolicy.defaults(),
                CostModel.defaults());
        List<StrategyEvaluation> evaluations = new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING)
                .generate(chain, Holdings.cashOnly(new BigDecimal("100000"))).stream()
                .map(c -> evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(0.35, 0.25, "test")))
                .toList();
        RankingResult ranking = new StrategyRanker(registry).rank(evaluations,
                new MarketRegime(MarketRegime.Direction.BULLISH, MarketRegime.Volatility.NORMAL),
                new PortfolioContext(new BigDecimal("100000"), BigDecimal.ZERO, null, Map.of()));
        assertThat(ranking.noTrade()).isFalse();

        CapitalAllocator allocator = new CapitalAllocator(new CapitalGuardian(RiskPolicy.defaults()), 10);
        CapitalAllocator.Plan plan = allocator.allocate(ranking,
                e -> new CapitalAllocator.StrategyContext(stress.test(e.candidate().legs(), chain.underlyingPrice()),
                        "Tech", "megacap"),
                CapitalGuardianTest.flat(), KillSwitchState.ACTIVE, NOW);

        assertThat(plan.noTrade()).isFalse();
        assertThat(plan.allocations()).allMatch(a -> a.quantity() > 0 && a.quantity() <= 10);
        BigDecimal totalMaxLoss = plan.allocations().stream()
                .map(a -> a.evaluation().payoff().maxLoss().multiply(BigDecimal.valueOf(a.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        // Everything is in one underlying, so the 5% underlying limit caps total worst-case loss at $5,000.
        assertThat(totalMaxLoss).isLessThanOrEqualTo(new BigDecimal("5000"));
        assertThat(plan.skipped()).isNotEmpty();
        assertThat(plan.cashUnused()).isGreaterThan(new BigDecimal("50000"));
    }

    @Test
    void coveredCallOnHeldSharesAddsOnlyTheShortCallsDelta() {
        StrategyEvaluator evaluator = new StrategyEvaluator(StrategyRegistry.defaults(), TestChains.PRICING,
                LiquidityPolicy.defaults(), CostModel.defaults());
        StrategyEvaluation covered = new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING)
                .generate(chain, new Holdings(100, new BigDecimal("100000"))).stream()
                .filter(c -> c.type() == StrategyType.COVERED_CALL && c.usesHeldShares())
                .findFirst()
                .map(c -> evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(0.35, 0.25, "test")))
                .orElseThrow();

        TradeProposal proposal = Proposals.open(DecisionType.ENTER, covered, 1, BigDecimal.ZERO,
                stress.test(covered.candidate().legs(), chain.underlyingPrice()), "Tech", "megacap");

        // The 100 shares are already in the portfolio's delta; only the short call is new.
        assertThat(covered.greeks().delta().doubleValue()).isPositive();
        assertThat(proposal.deltaPerUnit().doubleValue()).isNegative().isGreaterThan(-100);
        assertThat(proposal.deltaPerUnit()).isEqualByComparingTo(StrategyRanker.incrementalDelta(covered));
    }

    @Test
    void heldSharesCoverOnlyAsManyContractsAsTheyCanAcrossAllocations() {
        StrategyRegistry registry = StrategyRegistry.defaults();
        StrategyEvaluator evaluator = new StrategyEvaluator(registry, TestChains.PRICING, LiquidityPolicy.defaults(),
                CostModel.defaults());
        List<StrategyEvaluation> covered = new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING)
                .generate(chain, new Holdings(100, new BigDecimal("100000"))).stream()
                .filter(c -> c.type() == StrategyType.COVERED_CALL && c.usesHeldShares())
                .map(c -> evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(0.35, 0.25, "test")))
                .toList();
        assertThat(covered).isNotEmpty();
        // The same covered call ranked twice stands for two strategies competing for one lot.
        RankingResult.Ranked ranked = new RankingResult.Ranked(covered.get(0), BigDecimal.ZERO, 1.0, 1.0);
        RankingResult ranking = new RankingResult(List.of(ranked, ranked), List.of(),
                StrategyRegistry.CURRENT_VERSION);

        // Large enough that the limits alone would allow several units of a covered call.
        RiskState big = CapitalGuardianTest.state(List.of(), "1000000", "1000000", "0", "1000000", "0");
        CapitalAllocator allocator = new CapitalAllocator(new CapitalGuardian(RiskPolicy.defaults()), 10);
        CapitalAllocator.Plan plan = allocator.allocate(ranking,
                e -> new CapitalAllocator.StrategyContext(stress.test(e.candidate().legs(), chain.underlyingPrice()),
                        "Tech", "megacap"),
                big, KillSwitchState.ACTIVE, NOW, Map.of(chain.underlying(), 100L));

        // One lot of 100 shares covers exactly one call, however many covered calls rank.
        assertThat(plan.allocations()).hasSize(1);
        assertThat(plan.allocations().get(0).quantity()).isEqualTo(1);
        assertThat(plan.skipped()).hasSize(1).allMatch(s -> s.verdict().reasons().get(0).startsWith("No free shares"));

        CapitalAllocator.Plan none = allocator.allocate(ranking,
                e -> new CapitalAllocator.StrategyContext(stress.test(e.candidate().legs(), chain.underlyingPrice()),
                        "Tech", "megacap"),
                big, KillSwitchState.ACTIVE, NOW);
        assertThat(none.noTrade()).isTrue();
    }

    @Test
    void unknownStateRejectsEverythingWithoutCrashing() {
        StrategyEvaluator evaluator = new StrategyEvaluator(StrategyRegistry.defaults(), TestChains.PRICING,
                LiquidityPolicy.defaults(), CostModel.defaults());
        List<StrategyEvaluation> evaluations = new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING)
                .generate(chain, Holdings.cashOnly(new BigDecimal("100000"))).stream().limit(3)
                .map(c -> evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(0.35, 0.25, "test")))
                .toList();
        RankingResult ranking = new RankingResult(evaluations.stream()
                .map(e -> new RankingResult.Ranked(e, BigDecimal.ZERO, 1.0, 1.0))
                .toList(), List.of(), StrategyRegistry.CURRENT_VERSION);
        CapitalAllocator.Plan plan = new CapitalAllocator(new CapitalGuardian(RiskPolicy.defaults()), 5)
                .allocate(ranking, e -> new CapitalAllocator.StrategyContext(
                        stress.test(e.candidate().legs(), chain.underlyingPrice()), null, null),
                        null, KillSwitchState.ACTIVE, NOW);
        assertThat(plan.noTrade()).isTrue();
        assertThat(plan.skipped()).hasSize(3)
                .allMatch(s -> s.verdict().reasons().contains("Risk state is unknown"));
        assertThat(plan.cashUnused()).isNull();
    }

    @Test
    void proposalLossesIncludeTradingCosts() {
        StrategyEvaluator evaluator = new StrategyEvaluator(StrategyRegistry.defaults(), TestChains.PRICING,
                LiquidityPolicy.defaults(), CostModel.defaults());
        List<Leg> spread = List.of(TestChains.sell(get(chain, 45, OptionRight.PUT, 95)),
                TestChains.buy(get(chain, 45, OptionRight.PUT, 90)));
        StrategyEvaluation e = new CandidateGenerator(GenerationPolicy.defaults(), TestChains.PRICING)
                .generate(chain, Holdings.cashOnly(new BigDecimal("100000"))).stream()
                .filter(c -> c.legs().equals(spread)).findFirst()
                .map(c -> evaluator.evaluate(c, chain.underlyingPrice(), new Outlook(0.35, 0.25, "test")))
                .orElseGet(() -> evaluator.evaluate(new com.aioptionstrading.strategy.evaluation.Candidate(
                        StrategyType.BULL_PUT_SPREAD, chain.underlying(), spread, "test"),
                        chain.underlyingPrice(), new Outlook(0.35, 0.25, "test")));
        StressTester.StressResult s = stress.test(spread, chain.underlyingPrice());
        TradeProposal p = Proposals.open(DecisionType.ENTER, e, 1, BigDecimal.ZERO, s, null, null);
        BigDecimal costs = e.modeledValue().roundTripCost();
        assertThat(costs).isPositive();
        assertThat(p.maxLossPerUnit()).isEqualByComparingTo(e.payoff().maxLoss().add(costs));
        assertThat(p.stressLossPerUnit()).isEqualByComparingTo(s.worstLoss().add(costs));
    }

    @Test
    void haltedAccountAllocatesNothing() {
        RankingResult empty = new RankingResult(List.of(), List.of(), StrategyRegistry.CURRENT_VERSION);
        CapitalAllocator.Plan plan = new CapitalAllocator(new CapitalGuardian(RiskPolicy.defaults()), 5)
                .allocate(empty, e -> null, CapitalGuardianTest.flat(), KillSwitchState.HALTED, NOW);
        assertThat(plan.noTrade()).isTrue();
        assertThat(plan.cashUnused()).isEqualByComparingTo("100000");
    }
}
