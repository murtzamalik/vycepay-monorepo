package com.vycepay.common.kyc.dto;

/**
 * Result of Didit {@code POST /v3/session/}.
 * Callers: DiditApiAdapter → KycDiditFacade createSession.
 * Fields: sessionId, sessionToken, status, workflowId, vendorData, url, rawJson.
 */
public record DiditSessionCreated(
        String sessionId,
        String sessionToken,
        String status,
        String workflowId,
        String vendorData,
        String url,
        String rawJson
) {
}
