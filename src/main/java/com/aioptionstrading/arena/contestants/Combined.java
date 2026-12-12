package com.aioptionstrading.arena.contestants;

import com.aioptionstrading.arena.PointInTimeView;

/** Portfolio E: trades only when the technical rules and the flow read agree. */
public final class Combined extends DirectionalStrategy {

    private final TechnicalRules technical = new TechnicalRules();
    private final WhalesFlow flow = new WhalesFlow();

    @Override
    protected Read read(PointInTimeView view, String underlying) {
        Read t = technical.read(view, underlying);
        Read f = flow.read(view, underlying);
        if (t.direction() == 0 || t.direction() != f.direction()) {
            return new Read(0, 0, "technical and flow do not agree");
        }
        return new Read(t.direction(), (t.confidence() + f.confidence()) / 2, t.reason() + "; " + f.reason());
    }
}
