package com.aioptionstrading.marketdata;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * A company's reported statements, newest first. Amounts are in each statement's reporting
 * currency; any amount may be null when the company did not report it.
 */
public record CompanyFinancials(
        String ticker,
        List<IncomeStatement> incomeStatements,
        List<BalanceSheet> balanceSheets,
        List<CashFlowStatement> cashFlows,
        List<ReportedEarnings> earnings,
        DataProvenance provenance) {

    /** Whether a statement covers a fiscal year or a quarter. */
    public enum Period {
        ANNUAL,
        QUARTERLY,
        UNKNOWN;

        public static Period of(String reportType) {
            if (reportType == null) {
                return UNKNOWN;
            }
            return switch (reportType.trim().toLowerCase()) {
                case "annual" -> ANNUAL;
                case "quarterly" -> QUARTERLY;
                default -> UNKNOWN;
            };
        }
    }

    public record IncomeStatement(
            LocalDate fiscalPeriodEnd,
            Period period,
            String currency,
            BigDecimal totalRevenue,
            BigDecimal grossProfit,
            BigDecimal operatingIncome,
            BigDecimal netIncome,
            BigDecimal ebitda) {
    }

    public record BalanceSheet(
            LocalDate fiscalPeriodEnd,
            Period period,
            String currency,
            BigDecimal totalAssets,
            BigDecimal totalLiabilities,
            BigDecimal shareholderEquity,
            BigDecimal cashAndEquivalents,
            BigDecimal longTermDebt,
            BigDecimal sharesOutstanding) {
    }

    public record CashFlowStatement(
            LocalDate fiscalPeriodEnd,
            Period period,
            String currency,
            BigDecimal operatingCashFlow,
            BigDecimal capitalExpenditures,
            BigDecimal dividendsPaid) {
    }

    /**
     * Reported against estimated earnings per share for one period.
     *
     * @param surprisePercent the surprise as the provider reports it, in percent
     */
    public record ReportedEarnings(
            LocalDate fiscalPeriodEnd,
            Period period,
            LocalDate reportDate,
            BigDecimal reportedEps,
            BigDecimal estimatedEps,
            BigDecimal surprise,
            BigDecimal surprisePercent) {
    }

    /** The newest statement of the given period, or null when there is none. */
    public IncomeStatement latestIncomeStatement(Period period) {
        return incomeStatements.stream().filter(s -> s.period() == period).findFirst().orElse(null);
    }

    /** The newest balance sheet of the given period, or null when there is none. */
    public BalanceSheet latestBalanceSheet(Period period) {
        return balanceSheets.stream().filter(s -> s.period() == period).findFirst().orElse(null);
    }
}
