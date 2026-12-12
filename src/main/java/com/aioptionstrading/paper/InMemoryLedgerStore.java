package com.aioptionstrading.paper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** A ledger store for replays and tests. Its entries last as long as the object. */
public class InMemoryLedgerStore implements LedgerStore {

    private final List<LedgerEntry> entries = new ArrayList<>();
    private final Set<String> keys = new HashSet<>();

    @Override
    public synchronized boolean append(LedgerEntry entry) {
        if (!keys.add(entry.portfolio() + "|" + entry.kind() + "|" + entry.ref())) {
            return false;
        }
        entries.add(entry);
        return true;
    }

    @Override
    public synchronized List<LedgerEntry> entries(String portfolio) {
        return entries.stream().filter(e -> e.portfolio().equals(portfolio)).toList();
    }
}
