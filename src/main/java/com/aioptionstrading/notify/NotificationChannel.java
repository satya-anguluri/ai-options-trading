package com.aioptionstrading.notify;

/** Where notifications go. Throw to report a failed delivery; it is retried up to the limit. */
public interface NotificationChannel {

    String name();

    void deliver(Notification notification);
}
