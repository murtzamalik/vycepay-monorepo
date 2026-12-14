package com.vycepay.common.kyc.port;

import com.vycepay.common.kyc.dto.DiditDecision;
import com.vycepay.common.kyc.dto.DiditSessionCreated;

/**
 * Port for Didit Verification sessions (create + decision + media download).
 * Callers: DiditApiAdapter (impl), KycDiditFacade (orchestration).
 * No existing Didit port in repo (grep clean). User: implement after new live key.
 */
public interface DiditPort {

    /**
     * Creates a Didit session for the configured Basic KYC workflow.
     *
     * @param vendorData optional correlation id (e.g. national mobile)
     */
    DiditSessionCreated createSession(String vendorData);

    /**
     * Retrieves full decision / OCR / image URLs for a session.
     */
    DiditDecision retrieveDecision(String sessionId);

    /**
     * Downloads media bytes from a Didit image URL (sends API key when needed).
     */
    byte[] downloadMedia(String mediaUrl);
}
