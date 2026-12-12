package com.aioptionstrading.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aioptionstrading.TestAuth;
import com.aioptionstrading.account.AccountOwnerType;
import com.aioptionstrading.account.AccountService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Currency;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiSecurityTest {

    @Autowired MockMvc mvc;
    @Autowired AccountService accounts;
    @Autowired ApiAccessService access;
    @Autowired ApiPrincipalRepository principals;
    @Autowired ObjectMapper json;

    long account(String name) {
        return accounts.open(name, AccountOwnerType.INDIVIDUAL, null, Currency.getInstance("USD")).getId();
    }

    static String halt() {
        return "{\"reason\":\"test\",\"requestedBy\":\"test\"}";
    }

    @Test
    void everyApiCallNeedsAValidToken() throws Exception {
        mvc.perform(get("/api/v1/system")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"));
        mvc.perform(get("/api/v1/system").with(TestAuth.bearer("aot_wrong"))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/system").header("Authorization", "Basic dXNlcjpwYXNz"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/system").with(TestAuth.admin())).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void optionOmegaSignInIsForAdminsAndOnlyTheCallbackIsOpen() throws Exception {
        String viewer = access.issue("oo-viewer", ApiRole.VIEWER, Set.of()).token();

        mvc.perform(post("/api/v1/admin/option-omega/sign-in")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/admin/option-omega/sign-in").with(TestAuth.bearer(viewer)))
                .andExpect(status().isForbidden());
        // Option Omega is off in tests, so an admin reaches the controller and is told it is not set up.
        mvc.perform(post("/api/v1/admin/option-omega/sign-in").with(TestAuth.admin())).andExpect(status().isConflict());
        // The browser returning from Option Omega has no API token; the callback answers it.
        mvc.perform(get("/api/v1/option-omega/callback").param("state", "s").param("code", "c"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/option-omega/callback")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/option-omega/tools")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/option-omega/tools").with(TestAuth.admin())).andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void aViewerReadsOnlyItsAccountsAndChangesNothing() throws Exception {
        long mine = account("viewer-mine");
        long other = account("viewer-other");
        String token = access.issue("viewer-1", ApiRole.VIEWER, Set.of(mine)).token();

        mvc.perform(get("/api/v1/accounts/{id}", mine).with(TestAuth.bearer(token))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts/{id}/cash", mine).with(TestAuth.bearer(token))).andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts/{id}", other).with(TestAuth.bearer(token))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/accounts/{id}/risk/kill-switch/halt", mine).with(TestAuth.bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(halt())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/accounts").with(TestAuth.bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"x\"}")).andExpect(status().isForbidden());
    }

    @Test
    void anOperatorChangesOnlyItsAccounts() throws Exception {
        long mine = account("operator-mine");
        long other = account("operator-other");
        String token = access.issue("operator-1", ApiRole.OPERATOR, Set.of(mine)).token();

        mvc.perform(post("/api/v1/accounts/{id}/risk/kill-switch/halt", mine).with(TestAuth.bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(halt())).andExpect(status().isOk());
        mvc.perform(post("/api/v1/accounts/{id}/risk/kill-switch/halt", other).with(TestAuth.bearer(token))
                .contentType(MediaType.APPLICATION_JSON).content(halt())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/principals").with(TestAuth.bearer(token))).andExpect(status().isForbidden());
    }

    @Test
    void aRevokedTokenStopsWorking() throws Exception {
        long mine = account("revoke-mine");
        ApiAccessService.Issued issued = access.issue("revoke-1", ApiRole.VIEWER, Set.of(mine));
        mvc.perform(get("/api/v1/accounts/{id}", mine).with(TestAuth.bearer(issued.token()))).andExpect(status().isOk());

        access.revoke(issued.principal().getId());

        mvc.perform(get("/api/v1/accounts/{id}", mine).with(TestAuth.bearer(issued.token())))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unlistedRoutesAreDenied() throws Exception {
        mvc.perform(get("/api/v1/accounts").with(TestAuth.admin())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/accounts/not-a-number").with(TestAuth.admin())).andExpect(status().isForbidden());
    }

    @Test
    void anAdminIssuesTokensThatAreShownOnceAndStoredOnlyAsHashes() throws Exception {
        long mine = account("issued-mine");
        String body = mvc.perform(post("/api/v1/admin/principals").with(TestAuth.admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"dashboard\",\"role\":\"VIEWER\",\"accountIds\":[" + mine + "]}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.principal.role").value("VIEWER"))
                .andReturn().getResponse().getContentAsString();
        String token = json.readTree(body).path("token").asText();
        assertThat(token).startsWith(Tokens.PREFIX).hasSizeGreaterThan(40);

        String listed = mvc.perform(get("/api/v1/admin/principals").with(TestAuth.admin()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(listed).contains("dashboard").doesNotContain(token);
        JsonNode first = json.readTree(listed).get(0);
        assertThat(first.has("token")).isFalse();
        assertThat(principals.findByTokenSha256(Tokens.sha256(token))).isPresent();
        assertThat(principals.findAll()).noneMatch(p -> p.toString().contains(token));

        mvc.perform(get("/api/v1/accounts/{id}", mine).with(TestAuth.bearer(token))).andExpect(status().isOk());
    }

    @Test
    void aDuplicateNameIsAConflictAndANullAccountIsABadRequest() throws Exception {
        String body = "{\"name\":\"dup-api\",\"role\":\"VIEWER\",\"accountIds\":[]}";
        mvc.perform(post("/api/v1/admin/principals").with(TestAuth.admin())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/admin/principals").with(TestAuth.admin())
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/admin/principals").with(TestAuth.admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"null-account\",\"role\":\"VIEWER\",\"accountIds\":[null]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void theBootstrapAdminComesFromTheConfiguredHash() {
        assertThat(access.authenticate(TestAuth.ADMIN_TOKEN)).get().extracting(ApiPrincipal::getRole)
                .isEqualTo(ApiRole.ADMIN);
        assertThat(access.authenticate(null)).isEmpty();
        assertThat(access.authenticate("")).isEmpty();
    }

    @Test
    void namesMustBeUniqueAndAccountsReal() {
        access.issue("unique-1", ApiRole.VIEWER, Set.of());
        assertThatThrownBy(() -> access.issue("unique-1", ApiRole.VIEWER, Set.of())).hasMessageContaining("exists");
        assertThatThrownBy(() -> access.issue("ghost", ApiRole.VIEWER, Set.of(987654L)))
                .hasMessageContaining("987654");
        assertThatThrownBy(() -> new SecurityProperties("not-a-hash")).hasMessageContaining("SHA-256");
    }
}
