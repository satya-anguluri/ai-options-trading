package com.aioptionstrading.api.v1;

import com.aioptionstrading.security.ApiAccessService;
import com.aioptionstrading.security.ApiPrincipal;
import com.aioptionstrading.security.ApiRole;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** API access management. Admin only. */
@RestController
@RequestMapping(ApiV1.BASE + "/admin/principals")
public class AccessController {

    private final ApiAccessService access;

    public AccessController(ApiAccessService access) {
        this.access = access;
    }

    public record IssueRequest(@NotNull @Pattern(regexp = "[A-Za-z0-9._-]{1,80}") String name, @NotNull ApiRole role,
            Set<@NotNull Long> accountIds) {
    }

    public record PrincipalView(Long id, String name, ApiRole role, Set<Long> accountIds, Instant createdAt,
            Instant revokedAt) {
        static PrincipalView of(ApiPrincipal p) {
            return new PrincipalView(p.getId(), p.getName(), p.getRole(), p.getAccountIds(), p.getCreatedAt(),
                    p.getRevokedAt());
        }
    }

    /** The token appears in this response only. */
    public record IssuedView(PrincipalView principal, String token) {
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IssuedView issue(@Valid @RequestBody IssueRequest request) {
        ApiAccessService.Issued issued = access.issue(request.name(), request.role(), request.accountIds());
        return new IssuedView(PrincipalView.of(issued.principal()), issued.token());
    }

    @GetMapping
    public List<PrincipalView> list() {
        return access.all().stream().map(PrincipalView::of).toList();
    }

    @PostMapping("/{id}/revoke")
    public PrincipalView revoke(@PathVariable long id) {
        return PrincipalView.of(access.revoke(id));
    }
}
