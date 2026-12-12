package com.aioptionstrading.intelligence.discovery;

import java.util.List;

/** The ranked tickers, best first, and every candidate left out with why. */
public record RankedUniverse(String policyVersion, List<Ranked> included, List<Excluded> excluded) {

    public RankedUniverse {
        included = List.copyOf(included);
        excluded = List.copyOf(excluded);
    }

    /** @param missing metrics the provider did not give, which earned no credit */
    public record Ranked(int rank, String ticker, UniverseCandidate.Kind kind, double score, List<String> missing) {
        public Ranked {
            missing = List.copyOf(missing);
        }
    }

    public record Excluded(String ticker, List<String> reasons) {
        public Excluded {
            reasons = List.copyOf(reasons);
        }
    }

    public List<String> tickers() {
        return included.stream().map(Ranked::ticker).toList();
    }
}
