package com.aioptionstrading.entry;

/** How an addition relates to the last entry price. */
public enum AdditionKind {
    /** A planned next stage at about the same price. */
    STAGED,
    /** Adding after the price moved in the trade's favour. */
    AVERAGE_UP,
    /** Adding after the price moved against the trade; only with fresh confirmation of the thesis. */
    AVERAGE_DOWN
}
