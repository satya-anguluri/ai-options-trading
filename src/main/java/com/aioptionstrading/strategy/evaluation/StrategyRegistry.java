package com.aioptionstrading.strategy.evaluation;

import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Versioned registry of supported strategies. Every type is available for analysis and
 * simulation. Execution is enabled only for defined-risk or fully covered strategies; uncovered
 * short options and unbounded-loss strategies are analysis-only in this version. A change to
 * eligibility is a new registry version, and that version is recorded with every evaluation.
 */
public final class StrategyRegistry {

    public static final String CURRENT_VERSION = "2026.12.0";

    private final String version;
    private final Map<StrategyType, StrategyDefinition> definitions;

    private StrategyRegistry(String version, Map<StrategyType, StrategyDefinition> definitions) {
        this.version = version;
        this.definitions = Collections.unmodifiableMap(definitions);
    }

    /** The default registry: everything analysable, uncovered and unbounded-loss strategies not executable. */
    public static StrategyRegistry defaults() {
        return withExecutionDisabled(CURRENT_VERSION, Set.of());
    }

    /**
     * A registry that additionally disables execution of {@code disabled}. Used to switch off a
     * strategy without a code change; the caller supplies a distinct version label.
     */
    public static StrategyRegistry withExecutionDisabled(String version, Set<StrategyType> disabled) {
        Map<StrategyType, StrategyDefinition> map = new EnumMap<>(StrategyType.class);
        for (StrategyType type : StrategyType.values()) {
            boolean unsafe = type.uncoveredShortOrUnboundedLoss();
            boolean eligible = !unsafe && !disabled.contains(type);
            String note = unsafe
                    ? "Analysis only: uncovered short option or unbounded loss"
                    : disabled.contains(type) ? "Execution disabled by configuration" : "Defined risk or fully covered";
            map.put(type, new StrategyDefinition(type, version, true, eligible, note));
        }
        return new StrategyRegistry(version, map);
    }

    public String version() {
        return version;
    }

    public StrategyDefinition definition(StrategyType type) {
        return definitions.get(type);
    }

    public Collection<StrategyDefinition> definitions() {
        return definitions.values();
    }
}
