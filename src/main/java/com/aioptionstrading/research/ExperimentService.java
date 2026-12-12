package com.aioptionstrading.research;

import com.aioptionstrading.common.NotFoundException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Runs research requests through the router and records every run, including the ones that could
 * not run, so each result can be traced to its exact request and the capabilities it was judged by.
 */
public class ExperimentService {

    /** One canonical JSON form: sorted keys, ISO dates, plain decimals. */
    static final ObjectMapper CANONICAL = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .enable(com.fasterxml.jackson.core.JsonGenerator.Feature.WRITE_BIGDECIMAL_AS_PLAIN)
            .build();

    private final ResearchRouter router;
    private final ExperimentRepository experiments;
    private final Clock clock;

    public ExperimentService(ResearchRouter router, ExperimentRepository experiments, Clock clock) {
        this.router = router;
        this.experiments = experiments;
        this.clock = clock;
    }

    public ExperimentRecord run(BacktestRequest request) {
        String reference = "rr-" + UUID.randomUUID();
        ResearchRouter.Routed routed = router.route(request, reference);
        String requestJson = canonical(request);
        return experiments.save(new ExperimentRecord(key(requestJson), request, requestJson,
                canonical(routed.capabilities()), routed.outcome(), clock.instant()));
    }

    /** Runs a recorded request again exactly as it was, as a new run of the same experiment. */
    public ExperimentRecord rerun(long experimentId) {
        ExperimentRecord original = experiments.findById(experimentId)
                .orElseThrow(() -> new NotFoundException("Experiment " + experimentId + " not found"));
        try {
            return run(CANONICAL.readValue(original.getRequestJson(), BacktestRequest.class));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Recorded request " + experimentId + " cannot be read", e);
        }
    }

    public List<ExperimentRecord> runsOf(String experimentKey) {
        return experiments.findByExperimentKeyOrderByIdAsc(experimentKey);
    }

    public static String canonical(Object value) {
        try {
            return CANONICAL.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Cannot write " + value.getClass().getSimpleName(), e);
        }
    }

    /** SHA-256 of the canonical request: equal requests share a key. */
    public static String key(String canonicalRequest) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(canonicalRequest.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
