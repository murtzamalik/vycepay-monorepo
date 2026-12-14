package com.vycepay.kyc.domain.model.didit;

/**
 * Local Didit session lifecycle. Callers: KycDiditSession / KycDiditFacade.
 */
public enum DiditSessionStatus {
    CREATED,
    IN_PROGRESS,
    APPROVED,
    DECLINED,
    PENDING,
    IN_REVIEW,
    EXPIRED,
    SUBMITTED,
    UNKNOWN
}
