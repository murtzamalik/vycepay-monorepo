package com.vycepay.kyc.domain.model.didit;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Persisted Didit KYC session. Maps to {@code kyc_didit_session} (V19).
 * Callers: KycDiditFacade, KycOnboardingFacade (hydrate / mark submitted).
 */
@Entity
@Table(name = "kyc_didit_session")
public class KycDiditSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "customer_id", nullable = false)
    private Long customerId;

    @Column(name = "didit_session_id", nullable = false, length = 36)
    private String diditSessionId;

    @Column(name = "vendor_data", length = 128)
    private String vendorData;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.VARCHAR)
    @Column(name = "status", nullable = false, length = 32)
    private DiditSessionStatus status;

    @Column(name = "workflow_id", length = 36)
    private String workflowId;

    @Column(name = "session_token_hint", length = 16)
    private String sessionTokenHint;

    @Column(name = "decision_message", length = 512)
    private String decisionMessage;

    @Column(name = "first_name", length = 128)
    private String firstName;

    @Column(name = "middle_name", length = 128)
    private String middleName;

    @Column(name = "last_name", length = 128)
    private String lastName;

    @Column(name = "date_of_birth", length = 32)
    private String dateOfBirth;

    @Column(name = "gender", length = 32)
    private String gender;

    @Column(name = "id_number", length = 64)
    private String idNumber;

    @Column(name = "id_type", length = 16)
    private String idType;

    @Column(name = "address", length = 512)
    private String address;

    @Column(name = "id_front_url", length = 512)
    private String idFrontUrl;

    @Column(name = "id_back_url", length = 512)
    private String idBackUrl;

    @Column(name = "id_portrait_url", length = 512)
    private String idPortraitUrl;

    @Column(name = "selfie_url", length = 512)
    private String selfieUrl;

    @Column(name = "raw_create_json", columnDefinition = "JSON")
    private String rawCreateJson;

    @Column(name = "raw_decision_json", columnDefinition = "JSON")
    private String rawDecisionJson;

    @Column(name = "kyc_verification_id")
    private Long kycVerificationId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public void setCustomerId(Long customerId) {
        this.customerId = customerId;
    }

    public String getDiditSessionId() {
        return diditSessionId;
    }

    public void setDiditSessionId(String diditSessionId) {
        this.diditSessionId = diditSessionId;
    }

    public String getVendorData() {
        return vendorData;
    }

    public void setVendorData(String vendorData) {
        this.vendorData = vendorData;
    }

    public DiditSessionStatus getStatus() {
        return status;
    }

    public void setStatus(DiditSessionStatus status) {
        this.status = status;
    }

    public String getWorkflowId() {
        return workflowId;
    }

    public void setWorkflowId(String workflowId) {
        this.workflowId = workflowId;
    }

    public String getSessionTokenHint() {
        return sessionTokenHint;
    }

    public void setSessionTokenHint(String sessionTokenHint) {
        this.sessionTokenHint = sessionTokenHint;
    }

    public String getDecisionMessage() {
        return decisionMessage;
    }

    public void setDecisionMessage(String decisionMessage) {
        this.decisionMessage = decisionMessage;
    }

    public String getFirstName() {
        return firstName;
    }

    public void setFirstName(String firstName) {
        this.firstName = firstName;
    }

    public String getMiddleName() {
        return middleName;
    }

    public void setMiddleName(String middleName) {
        this.middleName = middleName;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastName(String lastName) {
        this.lastName = lastName;
    }

    public String getDateOfBirth() {
        return dateOfBirth;
    }

    public void setDateOfBirth(String dateOfBirth) {
        this.dateOfBirth = dateOfBirth;
    }

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = gender;
    }

    public String getIdNumber() {
        return idNumber;
    }

    public void setIdNumber(String idNumber) {
        this.idNumber = idNumber;
    }

    public String getIdType() {
        return idType;
    }

    public void setIdType(String idType) {
        this.idType = idType;
    }

    public String getAddress() {
        return address;
    }

    public void setAddress(String address) {
        this.address = address;
    }

    public String getIdFrontUrl() {
        return idFrontUrl;
    }

    public void setIdFrontUrl(String idFrontUrl) {
        this.idFrontUrl = idFrontUrl;
    }

    public String getIdBackUrl() {
        return idBackUrl;
    }

    public void setIdBackUrl(String idBackUrl) {
        this.idBackUrl = idBackUrl;
    }

    public String getIdPortraitUrl() {
        return idPortraitUrl;
    }

    public void setIdPortraitUrl(String idPortraitUrl) {
        this.idPortraitUrl = idPortraitUrl;
    }

    public String getSelfieUrl() {
        return selfieUrl;
    }

    public void setSelfieUrl(String selfieUrl) {
        this.selfieUrl = selfieUrl;
    }

    public String getRawCreateJson() {
        return rawCreateJson;
    }

    public void setRawCreateJson(String rawCreateJson) {
        this.rawCreateJson = rawCreateJson;
    }

    public String getRawDecisionJson() {
        return rawDecisionJson;
    }

    public void setRawDecisionJson(String rawDecisionJson) {
        this.rawDecisionJson = rawDecisionJson;
    }

    public Long getKycVerificationId() {
        return kycVerificationId;
    }

    public void setKycVerificationId(Long kycVerificationId) {
        this.kycVerificationId = kycVerificationId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
