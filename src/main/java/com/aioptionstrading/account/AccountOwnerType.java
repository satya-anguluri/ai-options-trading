package com.aioptionstrading.account;

/**
 * Who owns an account. {@link #ENTITY} exists so later phases can model entity accounts with
 * contributions, units and NAV; the core backlog only operates {@link #INDIVIDUAL} accounts.
 */
public enum AccountOwnerType {
    INDIVIDUAL,
    ENTITY
}
