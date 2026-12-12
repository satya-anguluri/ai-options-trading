package com.aioptionstrading.api.v1;

import com.aioptionstrading.common.ConflictException;
import com.aioptionstrading.paper.TickReport;
import com.aioptionstrading.paper.app.PaperTradingService;
import com.aioptionstrading.paper.app.StrategyCandidateSource;
import java.time.Instant;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The paper portfolios running inside the application. Admin only. */
@RestController
@RequestMapping(ApiV1.BASE + "/admin/paper-trading")
public class PaperTradingController {

    private final ObjectProvider<PaperTradingService> service;

    public PaperTradingController(ObjectProvider<PaperTradingService> service) {
        this.service = service;
    }

    public record StatusView(Instant lastRun, List<PaperTradingService.Status> portfolios,
            List<StrategyCandidateSource.Look> ideas) {
    }

    /** Each portfolio's record, kill switch and recent runs, and the latest look at each ticker. */
    @GetMapping
    public StatusView status() {
        PaperTradingService s = require();
        return new StatusView(s.lastRun(), s.status(), s.ideas());
    }

    /** Runs every portfolio once now. Repeating it never sends an order twice. */
    @PostMapping("/run")
    public List<TickReport> run() {
        return require().runOnce();
    }

    private PaperTradingService require() {
        PaperTradingService s = service.getIfAvailable();
        if (s == null) {
            throw new ConflictException("Paper trading is off. Set PAPER_TRADING_ENABLED=true to run it.");
        }
        return s;
    }
}
