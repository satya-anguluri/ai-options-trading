package com.aioptionstrading.api.v1;

import com.aioptionstrading.risk.KillSwitchEvent;
import com.aioptionstrading.risk.KillSwitchService;
import com.aioptionstrading.risk.RiskCheck;
import com.aioptionstrading.risk.RiskCheckRepository;
import com.aioptionstrading.risk.RiskPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Risk controls. Halting is exposed because stopping is always safe. Recovery and resuming are
 * deliberately not exposed over HTTP until authentication exists (INT-015); they are available to
 * operators through {@link KillSwitchService}.
 */
@RestController
@RequestMapping(ApiV1.BASE + "/accounts/{accountId}/risk")
public class RiskController {

    private final KillSwitchService killSwitch;
    private final RiskCheckRepository checks;
    private final RiskPolicy policy;

    public RiskController(KillSwitchService killSwitch, RiskCheckRepository checks, RiskPolicy policy) {
        this.killSwitch = killSwitch;
        this.checks = checks;
        this.policy = policy;
    }

    public record KillSwitchView(String state, String policyVersion, List<EventView> history) {
    }

    public record EventView(String state, String reason, String changedBy, Instant changedAt) {
        static EventView of(KillSwitchEvent e) {
            return new EventView(e.getState().name(), e.getReason(), e.getChangedBy(), e.getChangedAt());
        }
    }

    public record HaltRequest(@NotBlank @Size(max = 500) String reason, @NotBlank @Size(max = 120) String requestedBy) {
    }

    public record CheckView(Long id, String action, String underlying, int requested, int approved, String status,
            List<String> reasons, String policyVersion, String killSwitch, Instant checkedAt) {
        static CheckView of(RiskCheck c) {
            return new CheckView(c.getId(), c.getAction().name(), c.getUnderlying(), c.getRequestedQuantity(),
                    c.getApprovedQuantity(), c.getStatus().name(), List.of(c.getReasons().split("\n")),
                    c.getPolicyVersion(), c.getKillSwitchState().name(), c.getCheckedAt());
        }
    }

    @GetMapping("/kill-switch")
    public KillSwitchView killSwitch(@PathVariable long accountId) {
        return new KillSwitchView(killSwitch.current(accountId).name(), policy.version(),
                killSwitch.history(accountId).stream().map(EventView::of).toList());
    }

    @PostMapping("/kill-switch/halt")
    public KillSwitchView halt(@PathVariable long accountId, @Valid @RequestBody HaltRequest request) {
        killSwitch.halt(accountId, request.reason(), request.requestedBy());
        return killSwitch(accountId);
    }

    @GetMapping("/checks")
    public List<CheckView> checks(@PathVariable long accountId) {
        killSwitch.current(accountId);
        return checks.findTop50ByAccountIdOrderByCheckedAtDescIdDesc(accountId).stream().map(CheckView::of).toList();
    }
}
