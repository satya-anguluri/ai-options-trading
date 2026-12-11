package com.aioptionstrading.api.v1;

import com.aioptionstrading.config.TradingEnvironmentGuard;
import java.util.Optional;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(ApiV1.BASE + "/system")
public class SystemController {

    private final TradingEnvironmentGuard guard;
    private final Optional<BuildProperties> build;

    public SystemController(TradingEnvironmentGuard guard, Optional<BuildProperties> build) {
        this.guard = guard;
        this.build = build;
    }

    public record SystemInfo(String application, String version, String tradingMode, boolean liveTradingEnabled) {
    }

    @GetMapping
    public SystemInfo info() {
        return new SystemInfo(
                "ai-options-trading",
                build.map(BuildProperties::getVersion).orElse("dev"),
                guard.runtimeMode().name(),
                guard.liveTradingEnabled());
    }
}
