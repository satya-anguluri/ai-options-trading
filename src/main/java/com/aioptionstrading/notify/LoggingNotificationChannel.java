package com.aioptionstrading.notify;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes notifications to the application log. It is the default until a real channel, such as mail or
 * a chat webhook, is configured; it needs no credentials.
 */
public class LoggingNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(LoggingNotificationChannel.class);

    @Override
    public String name() {
        return "log";
    }

    @Override
    public void deliver(Notification n) {
        log.info("[{}] {} {}: {}", n.getPortfolio(), n.getType(), n.getTitle(), n.getBody());
    }
}
