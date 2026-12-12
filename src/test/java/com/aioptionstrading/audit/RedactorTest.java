package com.aioptionstrading.audit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RedactorTest {

    private final Redactor redactor = new Redactor(new ObjectMapper());

    @Test
    void masksSensitiveFieldsByName() {
        Redactor.Result r = redactor.redact(Map.of("apiKey", "abc", "nested", Map.of("password", "x", "symbol", "SPY")));
        JsonNode p = r.payload();
        assertThat(p.get("apiKey").asText()).isEqualTo(Redactor.MASK);
        assertThat(p.get("nested").get("password").asText()).isEqualTo(Redactor.MASK);
        assertThat(p.get("nested").get("symbol").asText()).isEqualTo("SPY");
        assertThat(r.redactedPaths()).containsExactlyInAnyOrder("$.apiKey", "$.nested.password");
    }

    @Test
    void masksTokensAndLongNumbersInsideText() {
        Redactor.Result r = redactor.redact(Map.of(
                "header", "Bearer abc.def-123",
                "note", "used aot_abcdefghijklmnop today",
                "account", 1234567890123456L,
                "list", List.of("card 4111111111111111 on file")));
        JsonNode p = r.payload();
        assertThat(p.get("header").asText()).isEqualTo(Redactor.MASK);
        assertThat(p.get("note").asText()).isEqualTo("used " + Redactor.MASK + " today");
        assertThat(p.get("account").asText()).isEqualTo(Redactor.MASK);
        assertThat(p.get("list").get(0).asText()).isEqualTo("card " + Redactor.MASK + " on file");
    }

    @Test
    void leavesPricesQuantitiesAndOrdinaryTextAlone() {
        Redactor.Result r = redactor.redact(Map.of("limitPrice", "1.25", "quantity", 10, "occ", "SPY   261218C00500000",
                "orderId", 42));
        assertThat(r.redactedPaths()).isEmpty();
        assertThat(r.payload().get("occ").asText()).isEqualTo("SPY   261218C00500000");
    }

    @Test
    void masksBrokerKeyIdsAndNumbersThatEndASentence() {
        Redactor.Result r = redactor.redact(Map.of("keyId", "PKABCDEF", "key_id", "PK2",
                "note", "Charged card 4111111111111111.", "price", "0.1234567890123456"));
        JsonNode p = r.payload();
        assertThat(p.get("keyId").asText()).isEqualTo(Redactor.MASK);
        assertThat(p.get("key_id").asText()).isEqualTo(Redactor.MASK);
        assertThat(p.get("note").asText()).isEqualTo("Charged card " + Redactor.MASK + ".");
        assertThat(p.get("price").asText()).isEqualTo("0.1234567890123456");
    }
}
