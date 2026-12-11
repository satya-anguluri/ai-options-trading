package com.aioptionstrading.api.v1;

import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.account.TradingMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.Currency;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(ApiV1.BASE + "/accounts")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    public record OpenAccountRequest(
            @NotBlank @Size(max = 120) String name,
            AccountOwnerType ownerType,
            TradingMode tradingMode,
            @Pattern(regexp = "[A-Z]{3}") String baseCurrency) {
    }

    public record AccountView(Long id, String name, String ownerType, String tradingMode, String baseCurrency,
            String status, Instant createdAt) {

        static AccountView of(Account a) {
            return new AccountView(a.getId(), a.getName(), a.getOwnerType().name(), a.getTradingMode().name(),
                    a.getBaseCurrency().getCurrencyCode(), a.getStatus().name(), a.getCreatedAt());
        }
    }

    @PostMapping
    public ResponseEntity<AccountView> open(@Valid @RequestBody OpenAccountRequest request) {
        Account account = accounts.open(
                request.name(),
                request.ownerType() == null ? AccountOwnerType.INDIVIDUAL : request.ownerType(),
                request.tradingMode(),
                currency(request.baseCurrency()));
        return ResponseEntity.created(URI.create(ApiV1.BASE + "/accounts/" + account.getId()))
                .body(AccountView.of(account));
    }

    /** Three capital letters can still be a code ISO 4217 does not know, such as "ZZZ"; that is a bad request. */
    private static Currency currency(String code) {
        if (code == null) {
            return Currency.getInstance("USD");
        }
        try {
            return Currency.getInstance(code);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown currency code: " + code);
        }
    }

    @GetMapping("/{accountId}")
    public AccountView get(@PathVariable long accountId) {
        return AccountView.of(accounts.require(accountId));
    }
}
