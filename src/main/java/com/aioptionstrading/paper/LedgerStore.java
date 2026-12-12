package com.aioptionstrading.paper;

import java.util.List;

/** Keeps ledger entries. Implementations must refuse a second entry with the same portfolio, kind and ref. */
public interface LedgerStore {

    /** Adds the entry unless one with its portfolio, kind and ref exists. Returns whether it was added. */
    boolean append(LedgerEntry entry);

    /** Every entry of the portfolio, oldest first. */
    List<LedgerEntry> entries(String portfolio);
}
