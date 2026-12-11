package com.aioptionstrading.config;

import com.aioptionstrading.account.TradingMode;
import org.springframework.stereotype.Component;

/**
 * Keeps paper and live trading apart, failing closed.
 *
 * <ul>
 *   <li>A paper runtime refuses to start if any live credential is configured, so live keys can't
 *       leak into a paper deployment.</li>
 *   <li>A live runtime refuses to start unless {@code trading.live.enabled=true} was set
 *       explicitly, and refuses paper credentials.</li>
 *   <li>At run time, an account may only be used by a runtime of the same mode.</li>
 * </ul>
 *
 * <p>This foundation contains no live order execution. Live execution is a later, separately
 * authorized story (INT-013).
 */
@Component
public class TradingEnvironmentGuard {

    private final TradingProperties properties;

    public TradingEnvironmentGuard(TradingProperties properties) {
        this.properties = properties;
        validateStartup(properties);
    }

    static void validateStartup(TradingProperties properties) {
        TradingMode mode = properties.mode();
        if (mode == TradingMode.PAPER) {
            if (properties.live().enabled()) {
                throw new IllegalStateException(
                        "trading.live.enabled=true is not allowed while trading.mode=PAPER");
            }
            if (properties.live().credentials().isPresent()) {
                throw new IllegalStateException(
                        "Live brokerage credentials are configured in a PAPER runtime; remove them");
            }
        } else {
            if (!properties.live().enabled()) {
                throw new IllegalStateException(
                        "trading.mode=LIVE requires trading.live.enabled=true to be set explicitly");
            }
            if (properties.paper().credentials().isPresent()) {
                throw new IllegalStateException(
                        "Paper brokerage credentials are configured in a LIVE runtime; remove them");
            }
        }
    }

    public TradingMode runtimeMode() {
        return properties.mode();
    }

    public boolean liveTradingEnabled() {
        return properties.mode() == TradingMode.LIVE && properties.live().enabled();
    }

    /** Throws unless an account of {@code accountMode} may be used by this runtime. */
    public void requireRuntimeMode(TradingMode accountMode) {
        if (accountMode != properties.mode()) {
            throw new TradingModeViolationException(
                    "This " + properties.mode() + " runtime cannot act on a " + accountMode + " account");
        }
    }
}
