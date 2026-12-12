package com.aioptionstrading.arena.contestants;

import com.aioptionstrading.arena.PointInTimeView;
import com.aioptionstrading.arena.Signal;
import java.util.Optional;

/** Portfolio C: the day's published Unusual Whales read, when it is at least moderately strong. */
public final class WhalesFlow extends DirectionalStrategy {

    public static final String SOURCE = "whales";

    @Override
    protected Read read(PointInTimeView view, String underlying) {
        Optional<Signal> s = view.signal(SOURCE, underlying);
        if (s.isEmpty() || s.get().direction() == 0 || s.get().strength() < 0.5) {
            return new Read(0, 0, "no strong flow read");
        }
        return new Read(s.get().direction(), s.get().strength(), "Whales flow read " + s.get().strength());
    }
}
