package com.aioptionstrading.api.v1;

import com.aioptionstrading.order.TradeOrder;
import com.aioptionstrading.portfolio.CashBalance;
import com.aioptionstrading.portfolio.PortfolioQueryService;
import com.aioptionstrading.portfolio.Position;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Read-only views of one account's holdings, orders and cash. Monetary values are decimal strings. */
@RestController
@RequestMapping(ApiV1.BASE + "/accounts/{accountId}")
public class PortfolioController {

    private final PortfolioQueryService portfolio;

    public PortfolioController(PortfolioQueryService portfolio) {
        this.portfolio = portfolio;
    }

    public record PositionView(Long id, Long instrumentId, Long optionContractId, int quantity, String averagePrice,
            String realizedPnl, Instant openedAt, Instant updatedAt) {

        static PositionView of(Position p) {
            return new PositionView(p.getId(), p.getInstrumentId(), p.getOptionContractId(), p.getQuantity(),
                    plain(p.getAveragePrice()), plain(p.getRealizedPnl()), p.getOpenedAt(), p.getUpdatedAt());
        }
    }

    public record OrderView(Long id, String clientOrderId, String brokerOrderId, String tradingMode, String orderType,
            String timeInForce, String limitPrice, int quantity, String status, int legCount, Instant createdAt,
            Instant submittedAt, Instant updatedAt) {

        static OrderView of(TradeOrder o) {
            return new OrderView(o.getId(), o.getClientOrderId(), o.getBrokerOrderId(), o.getTradingMode().name(),
                    o.getOrderType().name(), o.getTimeInForce().name(), plain(o.getLimitPrice()), o.getQuantity(),
                    o.getStatus().name(), o.getLegs().size(), o.getCreatedAt(), o.getSubmittedAt(), o.getUpdatedAt());
        }
    }

    public record CashView(LocalDate asOf, String currency, String total, String settled, String unsettled) {

        static CashView of(CashBalance c) {
            return new CashView(c.asOf(), c.total().currency().getCurrencyCode(), plain(c.total().amount()),
                    plain(c.settled().amount()), plain(c.unsettled().amount()));
        }
    }

    @GetMapping("/positions")
    public List<PositionView> positions(@PathVariable long accountId) {
        return portfolio.positions(accountId).stream().map(PositionView::of).toList();
    }

    @GetMapping("/orders")
    public List<OrderView> orders(@PathVariable long accountId) {
        return portfolio.orders(accountId).stream().map(OrderView::of).toList();
    }

    @GetMapping("/cash")
    public CashView cash(@PathVariable long accountId) {
        return CashView.of(portfolio.cash(accountId));
    }

    private static String plain(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }
}
