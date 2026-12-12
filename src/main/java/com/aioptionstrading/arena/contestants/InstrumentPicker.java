package com.aioptionstrading.arena.contestants;

import com.aioptionstrading.arena.Bar;
import com.aioptionstrading.arena.Instrument;
import com.aioptionstrading.arena.PointInTimeView;
import com.aioptionstrading.arena.Quote;
import com.aioptionstrading.market.OptionRight;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.Optional;

/** Picks the quoted option nearest the money with 20 to 45 days left, closest to 30 days on ties. */
final class InstrumentPicker {

    private InstrumentPicker() {
    }

    static Optional<Instrument> nearTheMoney(PointInTimeView view, String underlying, OptionRight right) {
        Optional<Bar> bar = view.bar(underlying);
        if (bar.isEmpty()) {
            return Optional.empty();
        }
        double close = bar.get().close();
        return view.chain(underlying).stream()
                .filter(i -> i.right() == right)
                .filter(i -> {
                    long dte = ChronoUnit.DAYS.between(view.date(), i.expiry());
                    return dte >= 20 && dte <= 45;
                })
                .filter(i -> view.quote(i.key()).map(Quote::ask).orElse(0.0) > 0)
                .min(Comparator.comparingDouble((Instrument i) -> Math.abs(i.strike() - close))
                        .thenComparingLong(i -> Math.abs(ChronoUnit.DAYS.between(view.date(), i.expiry()) - 30))
                        .thenComparing(Instrument::key));
    }
}
