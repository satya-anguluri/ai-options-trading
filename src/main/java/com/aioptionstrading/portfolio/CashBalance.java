package com.aioptionstrading.portfolio;

import com.aioptionstrading.common.Money;
import java.time.LocalDate;

/** Cash for one account on a date: everything booked, and the part that has settled. */
public record CashBalance(LocalDate asOf, Money total, Money settled) {

    public Money unsettled() {
        return total.minus(settled);
    }
}
