package com.vycepay.common.kyc.dto;

/**
 * Mapped Didit {@code GET /v3/session/{id}/decision/} for KYC prefill + Choice media.
 * Callers: DiditApiAdapter, KycDiditFacade (GET identity + submit hydrate).
 * DOB from Didit is ISO {@code YYYY-MM-DD}; facade maps to {@code DD/MM/YYYY} for mobile.
 */
public record DiditDecision(
        String sessionId,
        String status,
        String statusNormalized,
        String vendorData,
        String workflowId,
        String firstName,
        String middleName,
        String lastName,
        String dateOfBirthIso,
        String genderRaw,
        String idNumber,
        String documentType,
        String address,
        String frontImageUrl,
        String backImageUrl,
        String portraitImageUrl,
        String selfieImageUrl,
        String decisionMessage,
        String rawJson
) {
    public boolean isApproved() {
        return "APPROVED".equalsIgnoreCase(statusNormalized);
    }
}
