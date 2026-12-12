package com.aioptionstrading.security;

/**
 * What an API caller may do. Roles are ordered: each includes everything below it.
 * <ul>
 *   <li>{@code VIEWER} reads the accounts it is granted.</li>
 *   <li>{@code OPERATOR} also changes those accounts, for example halting the kill switch.</li>
 *   <li>{@code ADMIN} reaches every account, opens accounts and manages API access.</li>
 * </ul>
 */
public enum ApiRole {
    VIEWER,
    OPERATOR,
    ADMIN;

    public boolean atLeast(ApiRole other) {
        return compareTo(other) >= 0;
    }
}
