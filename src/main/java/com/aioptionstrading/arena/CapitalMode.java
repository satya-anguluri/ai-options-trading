package com.aioptionstrading.arena;

/** Whether gains are used to size new trades. */
public enum CapitalMode {
    /** Size from the starting capital; gains are kept aside. */
    FIXED,
    /** Size from current equity, so gains and losses compound. */
    REINVEST
}
