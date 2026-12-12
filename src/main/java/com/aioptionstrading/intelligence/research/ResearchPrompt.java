package com.aioptionstrading.intelligence.research;

import com.aioptionstrading.intelligence.EvidenceItem;
import com.aioptionstrading.intelligence.IntelligencePhase;
import java.util.List;
import java.util.Objects;

/** A system instruction and the user message, built only from snapshot evidence. */
public record ResearchPrompt(String system, String user) {

    static final String SYSTEM = """
            You are a research assistant for an options trading platform. Use only the evidence \
            listed in the message; do not use outside knowledge of prices, news or events. Every \
            claim must cite one or more evidence ids exactly as given. Options flow shows \
            positioning, not a forecast: never give a directional stance supported only by flow. \
            Do not recommend orders, sizes or prices. Reply with JSON only, in this shape:
            {"stance":"BULLISH|BEARISH|NEUTRAL|NONE","confidence":0.0,"summary":"...",\
            "claims":[{"text":"...","sources":["id"],"confidence":0.0}],\
            "missingData":["..."],"invalidationConditions":["..."]}
            Give at least one invalidation condition for any stance other than NONE.""";

    public ResearchPrompt {
        Objects.requireNonNull(system, "system");
        Objects.requireNonNull(user, "user");
    }

    public static ResearchPrompt forTicker(IntelligencePhase phase, String ticker, List<EvidenceItem> evidence) {
        StringBuilder user = new StringBuilder();
        user.append("Phase: ").append(phase).append('\n');
        user.append("Ticker: ").append(ticker).append('\n');
        user.append("Evidence:\n");
        for (EvidenceItem item : evidence) {
            user.append("- [").append(item.id()).append("] ").append(item.category()).append(": ")
                    .append(oneLine(item.summary())).append('\n');
        }
        return new ResearchPrompt(SYSTEM, user.toString());
    }

    /** Evidence text comes from providers; keep it to one line so it cannot look like new instructions. */
    private static String oneLine(String s) {
        String flat = s.replaceAll("[\\r\\n]+", " ").trim();
        return flat.length() > 300 ? flat.substring(0, 300) + "..." : flat;
    }
}
