package com.aioptionstrading.arena.contestants;

import com.aioptionstrading.arena.Bar;
import com.aioptionstrading.arena.PointInTimeView;
import java.util.List;

/** Portfolio A: the 5-day average against the 20-day average, with a 0.5% gap to count. */
public final class TechnicalRules extends DirectionalStrategy {

    @Override
    protected Read read(PointInTimeView view, String underlying) {
        List<Bar> bars = view.history(underlying, 20);
        if (bars.size() < 20) {
            return new Read(0, 0, "not enough history");
        }
        double slow = bars.stream().mapToDouble(Bar::close).average().orElseThrow();
        double fast = bars.subList(15, 20).stream().mapToDouble(Bar::close).average().orElseThrow();
        double gap = (fast - slow) / slow;
        if (Math.abs(gap) < 0.005) {
            return new Read(0, 0, "averages too close");
        }
        return new Read(gap > 0 ? 1 : -1, Math.min(1, Math.abs(gap) * 20),
                String.format("5-day average %s 20-day by %.1f%%", gap > 0 ? "above" : "below", Math.abs(gap) * 100));
    }
}
