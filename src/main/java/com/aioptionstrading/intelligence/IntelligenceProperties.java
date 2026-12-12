package com.aioptionstrading.intelligence;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param seeds tickers always considered; recent flow adds more each run
 * @param etfs which seeds are ETFs
 * @param poolSize the most tickers priced per run, which bounds provider requests
 * @param scheduleEnabled run the pre-market, intraday and post-market reports on weekdays
 */
@ConfigurationProperties("intelligence")
public record IntelligenceProperties(
        @DefaultValue({"SPY", "QQQ", "IWM", "DIA", "XLF", "XLE", "XLK", "AAPL", "MSFT", "NVDA", "AMZN", "META", "TSLA"})
        List<String> seeds,
        @DefaultValue({"SPY", "QQQ", "IWM", "DIA", "XLF", "XLE", "XLK"}) List<String> etfs,
        @DefaultValue("40") int poolSize,
        @DefaultValue("PT24H") Duration flowLookback,
        @DefaultValue("3") int newsPerTicker,
        @DefaultValue("false") boolean scheduleEnabled) {
}
