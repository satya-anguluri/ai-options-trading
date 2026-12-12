package com.aioptionstrading.intelligence;

import com.aioptionstrading.common.MarketTime;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.transaction.annotation.Transactional;

/**
 * Produces and stores reports. A post-market review is built against the newest pre-market plan of
 * the same trading day. Each stored report keeps the snapshot it was built from, so it can be
 * checked against exactly what was known then.
 */
public class IntelligenceService {

    private final UnusualWhalesIntelligenceSource source;
    private final IntelligenceEngine engine;
    private final IntelligenceReportRepository reports;
    private final ObjectMapper json;
    private final Clock clock;

    public IntelligenceService(UnusualWhalesIntelligenceSource source, IntelligenceEngine engine,
            IntelligenceReportRepository reports, ObjectMapper json, Clock clock) {
        this.source = source;
        this.engine = engine;
        this.reports = reports;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public IntelligenceReport run(IntelligencePhase phase) {
        LocalDate day = MarketTime.today(clock);
        IntelligenceReport plan = phase == IntelligencePhase.POST_MARKET
                ? latest(day, IntelligencePhase.PRE_MARKET).orElse(null) : null;
        Set<String> planned = plan == null ? Set.of()
                : plan.briefs().stream().map(TickerBrief::ticker).collect(Collectors.toCollection(LinkedHashSet::new));
        UnusualWhalesIntelligenceSource.Collected collected = source.collect(phase, day, planned);
        IntelligenceReport report = engine.build(collected.snapshot(), collected.universe(), collected.inputs(),
                collected.closes(), plan);
        reports.save(new IntelligenceReportRecord(report, write(collected.snapshot()), write(report)));
        return report;
    }

    @Transactional(readOnly = true)
    public Optional<IntelligenceReport> latest(LocalDate day, IntelligencePhase phase) {
        return reports.findFirstByTradingDateAndPhaseOrderByIdDesc(day, phase).map(r -> read(r.getReportJson(),
                IntelligenceReport.class));
    }

    @Transactional(readOnly = true)
    public Optional<IntelligenceSnapshot> snapshot(long reportId) {
        return reports.findById(reportId).map(r -> read(r.getSnapshotJson(), IntelligenceSnapshot.class));
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not store intelligence report", e);
        }
    }

    private <T> T read(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Stored intelligence report cannot be read", e);
        }
    }
}
