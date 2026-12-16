package com.tradebotai.accounting;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradebotai.domain.enums.TradingEnvironment;
import com.tradebotai.exchange.BinanceDtos;
import com.tradebotai.persistence.entity.AccountBalanceSnapshotEntity;
import com.tradebotai.persistence.entity.CapitalReservationEntity;
import com.tradebotai.persistence.repo.AccountBalanceSnapshotRepository;
import com.tradebotai.persistence.repo.CapitalReservationRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Implements Section 8.6 Balance Model without double counting:
 * Total Balance, Available/Free, Locked, Reserved, Active Trade Investment, and Unallocated.
 */
@Service
public class AccountBalanceService {

    private final AccountBalanceSnapshotRepository snapshotRepository;
    private final CapitalReservationRepository reservationRepository;
    private final ObjectMapper objectMapper;

    public AccountBalanceService(
            AccountBalanceSnapshotRepository snapshotRepository,
            CapitalReservationRepository reservationRepository,
            ObjectMapper objectMapper
    ) {
        this.snapshotRepository = snapshotRepository;
        this.reservationRepository = reservationRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AccountBalanceSnapshotEntity recordSnapshot(
            TradingEnvironment environment,
            BinanceDtos.AccountInfo accountInfo
    ) {
        BinanceDtos.BalanceEntry usdt = accountInfo.balances().stream()
                .filter(b -> "USDT".equalsIgnoreCase(b.asset()))
                .findFirst()
                .orElse(new BinanceDtos.BalanceEntry("USDT", BigDecimal.ZERO, BigDecimal.ZERO));

        BigDecimal exchangeFree = usdt.free();
        BigDecimal exchangeLocked = usdt.locked();
        BigDecimal exchangeTotal = exchangeFree.add(exchangeLocked);

        List<CapitalReservationEntity> activeReservations = reservationRepository
                .findByEnvironmentAndStatusIn(environment.name(), List.of("RESERVED", "SHORTFALL_BLOCKED", "RELEASING"));

        BigDecimal totalReservedRemaining = BigDecimal.ZERO;
        BigDecimal totalActiveDeployed = BigDecimal.ZERO;
        for (CapitalReservationEntity res : activeReservations) {
            totalActiveDeployed = totalActiveDeployed.add(res.getDeployedPrincipalUsdt());
            BigDecimal undeployedReserved = res.getTotalReservedUsdt()
                    .subtract(res.getDeployedPrincipalUsdt())
                    .subtract(res.getActualFeesUsdt())
                    .max(BigDecimal.ZERO);
            totalReservedRemaining = totalReservedRemaining.add(undeployedReserved);
        }

        // Unallocated = exchangeFree minus bot-owned remaining reservations (never negative without flagging)
        BigDecimal rawUnallocated = exchangeFree.subtract(totalReservedRemaining);
        boolean discrepancy = rawUnallocated.compareTo(BigDecimal.ZERO) < 0;
        String discrepancyMsg = discrepancy
                ? "Exchange free USDT (" + exchangeFree.toPlainString()
                        + ") is below remaining bot reservations (" + totalReservedRemaining.toPlainString()
                        + "), likely due to external/manual trading or orders."
                : null;
        BigDecimal unallocated = rawUnallocated.max(BigDecimal.ZERO);

        List<BinanceDtos.BalanceEntry> nonUsdt = accountInfo.balances().stream()
                .filter(b -> !"USDT".equalsIgnoreCase(b.asset()))
                .filter(b -> b.free().compareTo(BigDecimal.ZERO) > 0 || b.locked().compareTo(BigDecimal.ZERO) > 0)
                .toList();

        String nonUsdtJson;
        try {
            nonUsdtJson = objectMapper.writeValueAsString(nonUsdt);
        } catch (JsonProcessingException ex) {
            nonUsdtJson = "[]";
        }

        AccountBalanceSnapshotEntity snapshot = new AccountBalanceSnapshotEntity();
        snapshot.setId(UUID.randomUUID());
        snapshot.setEnvironment(environment.name());
        snapshot.setExchangeFreeUsdt(exchangeFree);
        snapshot.setExchangeLockedUsdt(exchangeLocked);
        snapshot.setExchangeTotalUsdt(exchangeTotal);
        snapshot.setBotReservedUsdt(totalReservedRemaining);
        snapshot.setBotActiveInvestmentUsdt(totalActiveDeployed);
        snapshot.setUnallocatedUsdt(unallocated);
        snapshot.setExternalDiscrepancy(discrepancy);
        snapshot.setDiscrepancyMessage(discrepancyMsg);
        snapshot.setNonUsdtAssetsJson(nonUsdtJson);
        snapshot.setObservedAt(Instant.now());
        return snapshotRepository.save(snapshot);
    }

    @Transactional(readOnly = true)
    public BalanceOverviewDto getLatestOverview(TradingEnvironment environment) {
        return snapshotRepository.findTopByEnvironmentOrderByObservedAtDesc(environment.name())
                .map(s -> {
                    List<CapitalReservationEntity> activeReservations = reservationRepository
                            .findByEnvironmentAndStatusIn(environment.name(), List.of("RESERVED", "SHORTFALL_BLOCKED", "RELEASING"));
                    BigDecimal totalReservedRemaining = BigDecimal.ZERO;
                    BigDecimal totalActiveDeployed = BigDecimal.ZERO;
                    for (CapitalReservationEntity res : activeReservations) {
                        totalActiveDeployed = totalActiveDeployed.add(res.getDeployedPrincipalUsdt());
                        BigDecimal undeployedReserved = res.getTotalReservedUsdt()
                                .subtract(res.getDeployedPrincipalUsdt())
                                .subtract(res.getActualFeesUsdt())
                                .max(BigDecimal.ZERO);
                        totalReservedRemaining = totalReservedRemaining.add(undeployedReserved);
                    }
                    BigDecimal rawUnallocated = s.getExchangeFreeUsdt().subtract(totalReservedRemaining);
                    boolean discrepancy = rawUnallocated.compareTo(BigDecimal.ZERO) < 0;
                    String discrepancyMsg = discrepancy
                            ? "Exchange free USDT (" + s.getExchangeFreeUsdt().toPlainString()
                                    + ") is below remaining bot reservations (" + totalReservedRemaining.toPlainString()
                                    + "), likely due to external/manual trading or orders."
                            : null;
                    return new BalanceOverviewDto(
                            environment.name(),
                            s.getExchangeTotalUsdt(),
                            s.getExchangeFreeUsdt(),
                            s.getExchangeLockedUsdt(),
                            totalReservedRemaining,
                            totalActiveDeployed,
                            rawUnallocated.max(BigDecimal.ZERO),
                            discrepancy,
                            discrepancyMsg,
                            s.getObservedAt()
                    );
                })
                .orElse(new BalanceOverviewDto(
                        environment.name(),
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        BigDecimal.ZERO,
                        false,
                        null,
                        null
                ));
    }

    public record BalanceOverviewDto(
            String environment,
            BigDecimal totalUsdt,
            BigDecimal availableFreeUsdt,
            BigDecimal lockedUsdt,
            BigDecimal reservedUsdt,
            BigDecimal activeTradeInvestmentUsdt,
            BigDecimal unallocatedUsdt,
            boolean externalDiscrepancy,
            String discrepancyMessage,
            Instant observedAt
    ) {}
}
