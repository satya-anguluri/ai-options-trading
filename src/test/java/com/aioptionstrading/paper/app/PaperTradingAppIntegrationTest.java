package com.aioptionstrading.paper.app;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aioptionstrading.TestAuth;
import com.aioptionstrading.account.Account;
import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountRepository;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.intelligence.IntelligenceService;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesMarketData;
import com.aioptionstrading.marketdata.unusualwhales.UnusualWhalesStrategyInputs;
import java.time.Clock;
import java.util.Currency;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Paper trading switched on inside the application, with Unusual Whales mocked so nothing reaches the
 * network. The schedule is off ("-") so only the test runs the job, and it has its own database so its
 * ledger entries stay out of other tests.
 */
@SpringBootTest(properties = {"paper-trading.enabled=true", "paper-trading.cron=-",
        "spring.datasource.url=jdbc:h2:mem:paper_app;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaperTradingAppIntegrationTest {

    @MockitoBean
    UnusualWhalesMarketData marketData;

    @MockitoBean
    UnusualWhalesStrategyInputs inputs;

    @MockitoBean
    IntelligenceService intelligence;

    @Autowired
    MockMvc mvc;

    @Autowired
    AccountRepository accounts;

    @Autowired
    AccountService accountService;

    @Autowired
    JdbcTemplate jdbc;

    private Account linked(String portfolio) {
        Long id = jdbc.queryForObject("SELECT account_id FROM paper_portfolio_accounts WHERE portfolio_id = ?",
                Long.class, portfolio);
        return accounts.findById(id).orElseThrow();
    }

    @Test
    void bothPortfoliosRunOnTheirOwnPaperAccountsAndOnlyAdminsSeeThem() throws Exception {
        when(intelligence.latest(any(), any())).thenReturn(Optional.empty());

        assertThat(linked("p5k").getName()).isEqualTo("paper-p5k");
        assertThat(linked("p5k").getTradingMode()).isEqualTo(TradingMode.PAPER);
        assertThat(linked("p15k").getName()).isEqualTo("paper-p15k");

        mvc.perform(get("/api/v1/admin/paper-trading")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/paper-trading/run").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/v1/admin/paper-trading").with(TestAuth.admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.portfolios[0].portfolio").value("p5k"))
                .andExpect(jsonPath("$.portfolios[0].killSwitch").value("ACTIVE"))
                .andExpect(jsonPath("$.portfolios[0].summary.startingCash").value(5000))
                .andExpect(jsonPath("$.portfolios[1].portfolio").value("p15k"))
                .andExpect(jsonPath("$.portfolios[0].recentRuns.length()").value(1))
                .andExpect(jsonPath("$.lastRun").exists());
    }

    @Test
    void aPortfolioNeverAttachesToAnAccountThatOnlySharesItsName() {
        Account lookalike = accountService.open("paper-zz", AccountOwnerType.INDIVIDUAL, TradingMode.PAPER,
                Currency.getInstance("USD"));
        Clock clock = Clock.systemUTC();

        long first = PaperTradingConfiguration.account(jdbc, accountService, clock, "zz");
        assertThat(first).isNotEqualTo(lookalike.getId());
        assertThat(PaperTradingConfiguration.account(jdbc, accountService, clock, "zz")).isEqualTo(first);
    }
}
