package com.vycepay.kyc.infrastructure.persistence;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.vycepay.kyc.domain.model.didit.KycDiditSession;

/**
 * Persistence for Didit KYC sessions. Callers: KycDiditFacade.
 */
public interface KycDiditSessionRepository extends JpaRepository<KycDiditSession, Long> {

    Optional<KycDiditSession> findByDiditSessionId(String diditSessionId);

    Optional<KycDiditSession> findByDiditSessionIdAndCustomerId(String diditSessionId, Long customerId);
}
