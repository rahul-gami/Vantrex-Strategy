package com.tradebotai.domain.enums;

public enum OperationalState {
    RUNNING,
    PAUSED,
    API_DISCONNECTED,
    SYNCING,
    ORDER_PENDING,
    RECOVERY,
    ERROR,
    EXIT_PENDING,
    DEGRADED
}
