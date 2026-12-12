package com.aioptionstrading.intelligence.research;

import com.aioptionstrading.intelligence.EvidenceItem;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Turns a model's raw reply into {@link GroundedResearch}, keeping only what the evidence supports:
 * <ul>
 *   <li>a claim that cites no evidence, or only ids not in the snapshot, is dropped;</li>
 *   <li>any stance with no surviving claim becomes NONE, NEUTRAL included;</li>
 *   <li>a directional stance whose surviving claims rest only on flow, the market tide or liquidity
 *       figures becomes NONE;</li>
 *   <li>the summary is removed when any claim was dropped, since it could repeat that claim;</li>
 *   <li>a stance with no invalidation condition becomes NONE;</li>
 *   <li>confidence is clamped to 0..1 and capped by the claims that survived.</li>
 * </ul>
 */
public final class GroundedResearchParser {

    private static final int MAX_TEXT = 500;
    /**
     * Evidence that cannot carry a direction by itself: options flow, the market-wide premium tide
     * (which is also flow) and the liquidity figures used to rank the universe.
     */
    private static final Set<EvidenceItem.Category> NOT_DIRECTIONAL = EnumSet.of(EvidenceItem.Category.FLOW,
            EvidenceItem.Category.MARKET_TIDE, EvidenceItem.Category.DISCOVERY);
    private final ObjectMapper json;

    public GroundedResearchParser(ObjectMapper json) {
        this.json = json;
    }

    public GroundedResearch parse(String modelId, String raw, List<EvidenceItem> evidence) {
        JsonNode root;
        try {
            root = json.readTree(stripFence(raw));
        } catch (Exception e) {
            return GroundedResearch.rejected(modelId, "The model's reply was not valid JSON");
        }
        if (root == null || !root.isObject()) {
            return GroundedResearch.rejected(modelId, "The model's reply was not a JSON object");
        }
        Map<String, EvidenceItem> known = evidence.stream()
                .collect(Collectors.toMap(EvidenceItem::id, Function.identity(), (a, b) -> a));
        List<String> flags = new ArrayList<>();
        List<GroundedResearch.Claim> claims = new ArrayList<>();
        int dropped = 0;
        for (JsonNode c : root.path("claims")) {
            String text = text(c.path("text"));
            List<String> sources = new ArrayList<>();
            for (JsonNode s : c.path("sources")) {
                if (s.isTextual() && known.containsKey(s.asText()) && !sources.contains(s.asText())) {
                    sources.add(s.asText());
                }
            }
            if (text == null || sources.isEmpty()) {
                dropped++;
                continue;
            }
            claims.add(new GroundedResearch.Claim(text, sources, clamp(c.path("confidence").asDouble(0))));
        }
        if (dropped > 0) {
            flags.add(dropped + " claim(s) dropped for citing no evidence in the snapshot");
        }
        GroundedResearch.Stance stance = stance(root.path("stance").asText("NONE"));
        List<String> invalidation = strings(root.path("invalidationConditions"));
        if (stance != GroundedResearch.Stance.NONE && claims.isEmpty()) {
            flags.add("Stance " + stance + " removed: no grounded claims support it");
            stance = GroundedResearch.Stance.NONE;
        }
        if (stance == GroundedResearch.Stance.BULLISH || stance == GroundedResearch.Stance.BEARISH) {
            boolean onlyFlow = claims.stream().flatMap(c -> c.sources().stream())
                    .allMatch(id -> NOT_DIRECTIONAL.contains(known.get(id).category()));
            if (onlyFlow) {
                flags.add("Stance " + stance + " removed: flow, the market tide and liquidity alone are not a directional signal");
                stance = GroundedResearch.Stance.NONE;
            }
        }
        if (stance != GroundedResearch.Stance.NONE && invalidation.isEmpty()) {
            flags.add("Stance " + stance + " removed: no invalidation condition was given");
            stance = GroundedResearch.Stance.NONE;
        }
        double confidence = clamp(root.path("confidence").asDouble(0));
        double best = claims.stream().mapToDouble(GroundedResearch.Claim::confidence).max().orElse(0);
        if (confidence > best) {
            confidence = best;
            flags.add("Confidence capped at the strongest grounded claim");
        }
        if (stance == GroundedResearch.Stance.NONE) {
            confidence = Math.min(confidence, best);
        }
        String summary = text(root.path("summary"));
        if (summary != null && (dropped > 0 || claims.isEmpty())) {
            summary = null;
            flags.add("Summary removed: it may repeat a claim that was dropped");
        }
        return new GroundedResearch(GroundedResearch.Status.GROUNDED, modelId, stance, confidence,
                summary, claims, strings(root.path("missingData")), invalidation, flags);
    }

    private static String stripFence(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("```")) {
            int start = s.indexOf('\n');
            int end = s.lastIndexOf("```");
            if (start > 0 && end > start) {
                s = s.substring(start + 1, end);
            }
        }
        return s;
    }

    private static GroundedResearch.Stance stance(String s) {
        try {
            return GroundedResearch.Stance.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return GroundedResearch.Stance.NONE;
        }
    }

    private static List<String> strings(JsonNode node) {
        List<String> out = new ArrayList<>();
        for (JsonNode n : node) {
            String t = text(n);
            if (t != null) {
                out.add(t);
            }
        }
        return out;
    }

    private static String text(JsonNode node) {
        if (!node.isTextual() || node.asText().isBlank()) {
            return null;
        }
        String t = node.asText().trim();
        return t.length() > MAX_TEXT ? t.substring(0, MAX_TEXT) : t;
    }

    private static double clamp(double v) {
        return Double.isNaN(v) ? 0 : Math.max(0, Math.min(1, v));
    }
}
