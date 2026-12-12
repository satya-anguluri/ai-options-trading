package com.aioptionstrading.notify;

import java.time.Clock;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class NotificationConfiguration {

    @Bean
    @ConditionalOnMissingBean
    NotificationChannel notificationChannel() {
        return new LoggingNotificationChannel();
    }

    @Bean
    NotificationService notificationService(NotificationRepository repository, NotificationChannel channel,
            @Value("${notifications.max-attempts:5}") int maxAttempts, Clock clock) {
        return new NotificationService(repository, channel, maxAttempts, clock);
    }
}
