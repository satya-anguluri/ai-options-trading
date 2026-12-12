package com.aioptionstrading.notify;

public enum DeliveryStatus {
    PENDING,
    SENT,
    /** Every attempt failed; it will not be tried again. */
    FAILED
}
