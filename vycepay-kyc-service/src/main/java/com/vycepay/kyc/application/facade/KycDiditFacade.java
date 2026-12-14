package com.vycepay.kyc.application.facade;

import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vycepay.common.exception.BusinessException;
import com.vycepay.common.kyc.dto.DiditDecision;
import com.vycepay.common.kyc.dto.DiditSessionCreated;
import com.vycepay.common.kyc.port.DiditPort;
import com.vycepay.common.media.port.MediaStoragePort;
import com.vycepay.kyc.domain.model.didit.DiditSessionStatus;
import com.vycepay.kyc.domain.model.didit.KycDiditSession;
import com.vycepay.kyc.infrastructure.persistence.KycDiditSessionRepository;

/**
 * Orchestrates Didit KYC: create session, refresh decision, persist OCR + media (Option A).
 * Callers: KycDiditController, KycOnboardingFacade.
 */
@Service
public class KycDiditFacade {

    private static final Logger log = LoggerFactory.getLogger(KycDiditFacade.class);

    private final DiditPort diditPort;
    private final KycDiditSessionRepository sessionRepository;
    private final MediaStoragePort mediaStoragePort;

    public KycDiditFacade(DiditPort diditPort,
                          KycDiditSessionRepository sessionRepository,
                          MediaStoragePort mediaStoragePort) {
        this.diditPort = diditPort;
        this.sessionRepository = sessionRepository;
        this.mediaStoragePort = mediaStoragePort;
    }

    /**
     * Creates Didit session and persists local row bound to customer.
     */
    @Transactional
    public Map<String, Object> createSession(Long customerId, String vendorData) {
        DiditSessionCreated created = diditPort.createSession(vendorData);
        KycDiditSession session = sessionRepository
                .findByDiditSessionIdAndCustomerId(created.sessionId(), customerId)
                .orElseGet(KycDiditSession::new);
        if (session.getId() != null && !customerId.equals(session.getCustomerId())) {
            throw new BusinessException("DIDIT_SESSION_NOT_FOUND", "Didit session not found", HttpStatus.NOT_FOUND);
        }
        session.setCustomerId(customerId);
        session.setDiditSessionId(created.sessionId());
        session.setVendorData(created.vendorData() != null ? created.vendorData() : vendorData);
        session.setWorkflowId(created.workflowId());
        session.setStatus(mapStatus(created.status()));
        session.setSessionTokenHint(hint(created.sessionToken()));
        session.setRawCreateJson(created.rawJson());
        sessionRepository.save(session);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sessionId", created.sessionId());
        data.put("sessionToken", created.sessionToken());
        data.put("session_id", created.sessionId());
        data.put("session_token", created.sessionToken());
        return data;
    }

    /**
     * Refreshes Didit decision, downloads media when URLs present, returns mobile prefill map.
     */
    @Transactional
    public Map<String, Object> getIdentity(Long customerId, String sessionId) {
        KycDiditSession session = requireOwnedSession(customerId, sessionId);
        DiditDecision decision = diditPort.retrieveDecision(sessionId);
        applyDecision(session, decision);
        persistMediaIfNeeded(session, decision);
        sessionRepository.save(session);
        return toIdentityResponse(session, decision);
    }

    /**
     * Ensures session belongs to customer, Didit status Approved, media hydrated.
     */
    @Transactional
    public KycDiditSession requireApprovedForSubmit(Long customerId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new BusinessException("DIDIT_SESSION_REQUIRED",
                    "Didit session id is required", HttpStatus.BAD_REQUEST);
        }
        KycDiditSession session = requireOwnedSession(customerId, sessionId);
        if (session.getStatus() == DiditSessionStatus.SUBMITTED) {
            throw new BusinessException("DIDIT_SESSION_ALREADY_USED",
                    "Didit session was already used for KYC submit", HttpStatus.CONFLICT);
        }
        DiditDecision decision = diditPort.retrieveDecision(sessionId);
        applyDecision(session, decision);
        persistMediaIfNeeded(session, decision);
        sessionRepository.save(session);
        if (session.getStatus() != DiditSessionStatus.APPROVED) {
            String msg = session.getDecisionMessage() != null
                    ? session.getDecisionMessage()
                    : "Didit verification is not approved";
            throw new BusinessException("DIDIT_NOT_APPROVED", msg, HttpStatus.CONFLICT);
        }
        if (blank(session.getIdFrontUrl()) || blank(session.getSelfieUrl())) {
            throw new BusinessException("DIDIT_MEDIA_MISSING",
                    "Didit approved but ID/selfie images are not available yet", HttpStatus.CONFLICT);
        }
        return session;
    }

    public String loadMediaAsBase64(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return "";
        }
        byte[] bytes = mediaStoragePort.load(objectKey);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Transactional
    public void markSubmitted(KycDiditSession session, Long kycVerificationId) {
        session.setStatus(DiditSessionStatus.SUBMITTED);
        session.setKycVerificationId(kycVerificationId);
        sessionRepository.save(session);
    }

    public KycDiditSession findOwnedOrNull(Long customerId, String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return null;
        }
        return sessionRepository.findByDiditSessionIdAndCustomerId(sessionId.trim(), customerId).orElse(null);
    }

    private KycDiditSession requireOwnedSession(Long customerId, String sessionId) {
        return sessionRepository.findByDiditSessionIdAndCustomerId(sessionId.trim(), customerId)
                .orElseThrow(() -> new BusinessException("DIDIT_SESSION_NOT_FOUND",
                        "Didit session not found", HttpStatus.NOT_FOUND));
    }

    private void applyDecision(KycDiditSession session, DiditDecision decision) {
        session.setStatus(mapStatus(decision.statusNormalized()));
        session.setWorkflowId(decision.workflowId() != null ? decision.workflowId() : session.getWorkflowId());
        session.setVendorData(decision.vendorData() != null ? decision.vendorData() : session.getVendorData());
        session.setDecisionMessage(decision.decisionMessage());
        session.setFirstName(decision.firstName());
        session.setMiddleName(decision.middleName());
        session.setLastName(decision.lastName());
        session.setDateOfBirth(toMobileDob(decision.dateOfBirthIso()));
        session.setGender(toMobileGender(decision.genderRaw()));
        session.setIdNumber(decision.idNumber());
        session.setIdType(toChoiceIdType(decision.documentType()));
        session.setAddress(decision.address());
        session.setRawDecisionJson(decision.rawJson());
    }

    private void persistMediaIfNeeded(KycDiditSession session, DiditDecision decision) {
        String prefix = "kyc-didit/" + session.getCustomerId() + "/" + session.getDiditSessionId();
        if (blank(session.getIdFrontUrl()) && notBlank(decision.frontImageUrl())) {
            session.setIdFrontUrl(storeDownloaded(prefix, decision.frontImageUrl(), "id-front.jpg"));
        }
        if (blank(session.getIdBackUrl()) && notBlank(decision.backImageUrl())) {
            session.setIdBackUrl(storeDownloaded(prefix, decision.backImageUrl(), "id-back.jpg"));
        }
        if (blank(session.getIdPortraitUrl()) && notBlank(decision.portraitImageUrl())) {
            session.setIdPortraitUrl(storeDownloaded(prefix, decision.portraitImageUrl(), "id-portrait.jpg"));
        }
        if (blank(session.getSelfieUrl()) && notBlank(decision.selfieImageUrl())) {
            session.setSelfieUrl(storeDownloaded(prefix, decision.selfieImageUrl(), "selfie.jpg"));
        }
    }

    private String storeDownloaded(String prefix, String url, String hint) {
        try {
            byte[] bytes = diditPort.downloadMedia(url);
            if (bytes == null || bytes.length == 0) {
                return null;
            }
            return mediaStoragePort.store(prefix, "image/jpeg", bytes, hint);
        } catch (BusinessException ex) {
            log.warn("Didit media persist skipped hint={} code={}", hint, ex.getCode());
            return null;
        }
    }

    private Map<String, Object> toIdentityResponse(KycDiditSession session, DiditDecision decision) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", session.getStatus() != null ? session.getStatus().name() : decision.statusNormalized());
        data.put("sessionId", session.getDiditSessionId());
        data.put("firstName", session.getFirstName());
        data.put("middleName", session.getMiddleName() != null ? session.getMiddleName() : "");
        data.put("lastName", session.getLastName());
        data.put("dateOfBirth", session.getDateOfBirth());
        data.put("birthday", session.getDateOfBirth());
        data.put("gender", session.getGender());
        data.put("idNumber", session.getIdNumber());
        data.put("documentNumber", session.getIdNumber());
        data.put("idType", session.getIdType());
        data.put("documentKind", session.getIdType());
        data.put("address", session.getAddress());
        data.put("email", null);
        if (session.getDecisionMessage() != null) {
            data.put("message", session.getDecisionMessage());
        }
        return data;
    }

    static DiditSessionStatus mapStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return DiditSessionStatus.UNKNOWN;
        }
        String n = raw.trim().toUpperCase().replace(' ', '_');
        return switch (n) {
            case "NOT_STARTED", "CREATED" -> DiditSessionStatus.CREATED;
            case "IN_PROGRESS", "RESUBMITTED", "AWAITING_USER" -> DiditSessionStatus.IN_PROGRESS;
            case "APPROVED" -> DiditSessionStatus.APPROVED;
            case "DECLINED" -> DiditSessionStatus.DECLINED;
            case "IN_REVIEW", "PENDING" -> DiditSessionStatus.IN_REVIEW;
            case "EXPIRED", "ABANDONED", "KYC_EXPIRED" -> DiditSessionStatus.EXPIRED;
            case "SUBMITTED" -> DiditSessionStatus.SUBMITTED;
            default -> DiditSessionStatus.UNKNOWN;
        };
    }

    static String toMobileDob(String iso) {
        if (iso == null || iso.isBlank()) {
            return null;
        }
        String v = iso.trim();
        if (v.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return v.substring(8, 10) + "/" + v.substring(5, 7) + "/" + v.substring(0, 4);
        }
        return v;
    }

    static String toMobileGender(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String g = raw.trim();
        if (g.equalsIgnoreCase("F") || g.equals("0") || g.equals("2") || g.equalsIgnoreCase("Female")) {
            return "Female";
        }
        if (g.equalsIgnoreCase("M") || g.equals("1") || g.equalsIgnoreCase("Male")) {
            return "Male";
        }
        return g;
    }

    static String toChoiceIdType(String documentType) {
        if (documentType == null || documentType.isBlank()) {
            return "101";
        }
        String d = documentType.toLowerCase();
        if (d.contains("passport")) {
            return "103";
        }
        return "101";
    }

    private static String hint(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        return token.length() <= 16 ? token : token.substring(0, 16);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
