package com.aioptionstrading.api.v1;

import com.aioptionstrading.research.optionomega.McpClient;
import com.aioptionstrading.research.optionomega.McpException;
import com.aioptionstrading.research.optionomega.OptionOmegaProvider;
import com.aioptionstrading.research.optionomega.oauth.OAuthException;
import com.aioptionstrading.research.optionomega.oauth.OptionOmegaAccess;
import com.aioptionstrading.research.optionomega.oauth.OptionOmegaOAuth;
import com.aioptionstrading.security.ApiPrincipal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Browser sign-in to Option Omega. An admin starts it and opens the returned address; Option Omega
 * sends the browser back to the callback, which carries no API token, so it is open and trusts only
 * the single-use state it was given.
 */
@RestController
public class OptionOmegaSignInController {

    static final String ADMIN = ApiV1.BASE + "/admin/option-omega/sign-in";
    public static final String CALLBACK = ApiV1.BASE + "/option-omega/callback";

    private final OptionOmegaAccess access;
    private final OptionOmegaProvider provider;

    public OptionOmegaSignInController(OptionOmegaAccess access, OptionOmegaProvider provider) {
        this.access = access;
        this.provider = provider;
    }

    private static List<String> required(McpClient.Tool t) {
        if (t.inputSchema() == null || !t.inputSchema().path("required").isArray()) {
            return List.of();
        }
        List<String> names = new java.util.ArrayList<>();
        t.inputSchema().path("required").forEach(n -> names.add(n.asText()));
        return names;
    }

    /** A tool as listed, without its full schema. */
    public record ToolView(String name, List<String> required, String description) {
    }

    /** Lists Option Omega's tools with the current sign-in, so an admin can pick the backtest tool. */
    @GetMapping(ApiV1.BASE + "/admin/option-omega/tools")
    public List<ToolView> tools() {
        try {
            return provider.listTools().stream().map(t -> new ToolView(t.name(), required(t), t.description())).toList();
        } catch (McpException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage());
        }
    }

    @PostMapping(ADMIN)
    public OptionOmegaOAuth.Started start(@AuthenticationPrincipal ApiPrincipal principal) {
        return signIn().start(principal.getName());
    }

    @GetMapping(ADMIN)
    public OptionOmegaOAuth.Status status() {
        return signIn().status();
    }

    @DeleteMapping(ADMIN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void signOut() {
        signIn().signOut();
    }

    @GetMapping(value = CALLBACK, produces = MediaType.TEXT_PLAIN_VALUE)
    public String callback(@RequestParam(required = false) String state, @RequestParam(required = false) String code,
            @RequestParam(required = false) String error) {
        signIn().complete(state, code, error);
        return "Option Omega is connected. You can close this page.";
    }

    @ExceptionHandler(OAuthException.class)
    ResponseEntity<String> refused(OAuthException e) {
        return ResponseEntity.badRequest().contentType(MediaType.TEXT_PLAIN).body(e.getMessage());
    }

    private OptionOmegaOAuth signIn() {
        if (access.signIn() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Option Omega browser sign-in is not set up (it is off, or a fixed token is used)");
        }
        return access.signIn();
    }
}
