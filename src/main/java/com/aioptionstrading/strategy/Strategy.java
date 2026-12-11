package com.aioptionstrading.strategy;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * A versioned options strategy held by one account, made of one or more legs (for example a
 * vertical spread is two option legs). The strategy registry itself is a later story (INT-006).
 */
@Entity
@Table(name = "strategies")
public class Strategy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "strategy_type", nullable = false, length = 40)
    private String strategyType;

    @Column(name = "strategy_version", nullable = false, length = 40)
    private String strategyVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StrategyStatus status;

    @Column(name = "parameters_json", columnDefinition = "TEXT")
    private String parametersJson;

    @OneToMany(mappedBy = "strategy", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("legIndex ASC")
    private List<StrategyLeg> legs = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Strategy() {
    }

    public Strategy(Long accountId, String name, String strategyType, String strategyVersion, String parametersJson,
            Instant now) {
        this.accountId = Objects.requireNonNull(accountId, "accountId");
        this.name = Objects.requireNonNull(name, "name");
        this.strategyType = Objects.requireNonNull(strategyType, "strategyType");
        this.strategyVersion = Objects.requireNonNull(strategyVersion, "strategyVersion");
        this.parametersJson = parametersJson;
        this.status = StrategyStatus.DRAFT;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    public StrategyLeg addLeg(Long instrumentId, Long optionContractId, LegSide side, int ratioQuantity) {
        StrategyLeg leg = new StrategyLeg(this, legs.size(), instrumentId, optionContractId, side, ratioQuantity);
        legs.add(leg);
        return leg;
    }

    public Long getId() {
        return id;
    }

    public Long getAccountId() {
        return accountId;
    }

    public String getName() {
        return name;
    }

    public String getStrategyType() {
        return strategyType;
    }

    public String getStrategyVersion() {
        return strategyVersion;
    }

    public StrategyStatus getStatus() {
        return status;
    }

    public List<StrategyLeg> getLegs() {
        return Collections.unmodifiableList(legs);
    }
}
