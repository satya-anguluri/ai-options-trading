package com.aioptionstrading.risk;

import java.time.Instant;
import java.util.List;

/** The open portfolio checked against every limit at one moment. */
public record RiskAssessment(Instant at, String policyVersion, List<RiskBreach> breaches) {

    public RiskAssessment {
        breaches = List.copyOf(breaches);
    }

    public boolean withinLimits() {
        return breaches.isEmpty();
    }

    public List<RiskBreach> hard() {
        return breaches.stream().filter(b -> b.severity() == RiskBreach.Severity.HARD).toList();
    }

    public List<RiskBreach> soft() {
        return breaches.stream().filter(b -> b.severity() == RiskBreach.Severity.SOFT).toList();
    }
}
