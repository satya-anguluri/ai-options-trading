package com.aioptionstrading.arena.contestants;

import com.aioptionstrading.arena.ArenaStrategy;
import com.aioptionstrading.arena.Instrument;
import com.aioptionstrading.arena.PointInTimeView;
import com.aioptionstrading.arena.Proposal;
import com.aioptionstrading.market.OptionRight;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Buys a near-the-money call on a bullish read and a put on a bearish one. Subclasses give the read.
 * One instance serves one run, because it remembers which underlying each proposal was for.
 */
abstract class DirectionalStrategy implements ArenaStrategy {

    /** +1, -1 or 0, with confidence 0 to 1 and a reason. */
    protected record Read(int direction, double confidence, String reason) {
    }

    private final Map<String, Instrument> proposed = new HashMap<>();

    protected abstract Read read(PointInTimeView view, String underlying);

    @Override
    public List<Proposal> propose(PointInTimeView view) {
        List<Proposal> out = new ArrayList<>();
        for (String u : view.universe()) {
            Read r = read(view, u);
            if (r.direction() == 0) {
                continue;
            }
            OptionRight right = r.direction() > 0 ? OptionRight.CALL : OptionRight.PUT;
            InstrumentPicker.nearTheMoney(view, u, right).ifPresent(i -> {
                proposed.put(i.key(), i);
                out.add(new Proposal(i.key(), r.confidence(), r.reason()));
            });
        }
        out.sort(Comparator.comparingDouble(Proposal::confidence).reversed().thenComparing(Proposal::instrumentKey));
        return out;
    }

    @Override
    public boolean thesisInvalid(PointInTimeView view, String key) {
        Instrument i = proposed.get(key);
        if (i == null) {
            return false;
        }
        int held = i.right() == OptionRight.CALL ? 1 : -1;
        return read(view, i.underlying()).direction() != held;
    }
}
