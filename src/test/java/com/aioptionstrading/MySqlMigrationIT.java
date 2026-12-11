package com.aioptionstrading;

import static org.assertj.core.api.Assertions.assertThat;

import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.aioptionstrading.account.TradingMode;
import com.aioptionstrading.common.Money;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Runs every Flyway migration against a real MySQL 8.4 and boots the application with Hibernate
 * schema validation, so a migration that only works on H2 fails the build. Needs Docker; it is
 * skipped where Docker is not available and always runs in CI.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class MySqlMigrationIT {

    @Container
    @ServiceConnection
    static final MySQLContainer<?> MYSQL = new MySQLContainer<>("mysql:8.4");

    @Autowired Flyway flyway;
    @Autowired AccountService accounts;

    @Test
    void appliesAllMigrationsAndValidatesTheSchema() {
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.info().applied()).isNotEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(accounts.open("IT", AccountOwnerType.INDIVIDUAL, TradingMode.PAPER, Money.USD).getId()).isNotNull();
    }
}
