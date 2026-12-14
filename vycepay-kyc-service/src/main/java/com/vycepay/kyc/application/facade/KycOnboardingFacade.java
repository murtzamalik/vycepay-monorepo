package com.vycepay.kyc.application.facade;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.vycepay.common.logging.LoggingMdc;
import com.vycepay.common.logging.LoggingMdcKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vycepay.common.choicebank.dto.ChoiceBankResponse;
import com.vycepay.common.choicebank.errors.ChoiceBankResult;
import com.vycepay.common.choicebank.errors.ChoiceBankResponseAssessor;
import com.vycepay.common.choicebank.port.BankingProviderPort;
import com.vycepay.common.exception.BusinessException;
import com.vycepay.common.security.port.SensitiveDataEncryptionPort;
import com.vycepay.kyc.application.KycSubmitOutcome;
import com.vycepay.kyc.application.dto.KycProfileCommand;
import com.vycepay.kyc.application.service.OnboardingCredentialsService;
import com.vycepay.kyc.config.BiometricProperties;
import com.vycepay.kyc.domain.model.biometric.KycBiometricSession;
import com.vycepay.kyc.domain.model.didit.KycDiditSession;
import com.vycepay.kyc.domain.model.Customer;
import com.vycepay.kyc.domain.model.KycDisplayStatus;
import com.vycepay.kyc.domain.model.KycVerification;
import com.vycepay.kyc.infrastructure.activity.CustomerActivityRecorder;
import com.vycepay.kyc.infrastructure.persistence.CustomerRepository;
import com.vycepay.kyc.infrastructure.persistence.KycVerificationRepository;

/**
 * Orchestrates Choice Bank easy onboarding: submit, send OTP, confirm OTP.
 * Sets username/PIN on the shared customer row before Choice so credentials
 * roll back if Choice fails (same transaction).
 */
@Service
@ConditionalOnBean(BankingProviderPort.class)
public class KycOnboardingFacade {

    private static final Logger log = LoggerFactory.getLogger(KycOnboardingFacade.class);
    private static final String STATUS_SUBMITTED = "1";
    private static final String STATUS_APPROVED = "7";
    private static final String CUSTOMER_STATUS_ACTIVE = "ACTIVE";
    private static final String CUSTOMER_STATUS_SUSPENDED = "SUSPENDED";
    private static final String CUSTOMER_STATUS_DEACTIVATED = "DEACTIVATED";
    private static final String PATH_SUBMIT_EASY_ONBOARDING = "onboarding/v3/submitEasyOnboardingRequest";
    private static final String PATH_SEND_OTP = "common/sendOtp";
    private static final String PATH_RESEND_OTP = "common/resendOtp";
    private static final String PATH_CONFIRM_OPERATION = "common/confirmOperation";
    private static final String PATH_GET_ONBOARDING_STATUS = "onboarding/getOnboardingStatus";

    private final BankingProviderPort bankingProvider;
    private final ChoiceBankResponseAssessor choiceAssessor;
    private final CustomerRepository customerRepository;
    private final KycVerificationRepository kycRepository;
    private final OnboardingCredentialsService onboardingCredentialsService;
    private final SensitiveDataEncryptionPort encryptionPort;
    private final CustomerActivityRecorder activityRecorder;
    private final KycBiometricFacade biometricFacade;
    private final BiometricProperties biometricProperties;
    private final KycDiditFacade diditFacade;

    public KycOnboardingFacade(BankingProviderPort bankingProvider,
                               ChoiceBankResponseAssessor choiceAssessor,
                               CustomerRepository customerRepository,
                               KycVerificationRepository kycRepository,
                               OnboardingCredentialsService onboardingCredentialsService,
                               @Autowired(required = false) SensitiveDataEncryptionPort encryptionPort,
                               CustomerActivityRecorder activityRecorder,
                               @Autowired(required = false) KycBiometricFacade biometricFacade,
                               @Autowired(required = false) BiometricProperties biometricProperties,
                               @Autowired(required = false) KycDiditFacade diditFacade) {
        // Callers: KycController.submit; adds Didit path (diditSessionId) alongside biometric.
        // User: implement Didit after live key — Option A hydrate from Didit media.
        this.bankingProvider = bankingProvider;
        this.choiceAssessor = choiceAssessor;
        this.customerRepository = customerRepository;
        this.kycRepository = kycRepository;
        this.onboardingCredentialsService = onboardingCredentialsService;
        this.encryptionPort = encryptionPort;
        this.activityRecorder = activityRecorder;
        this.biometricFacade = biometricFacade;
        this.biometricProperties = biometricProperties;
        this.diditFacade = diditFacade;
    }

    /**
     * Ensures credentials, submits easy onboarding to Choice Bank, persists KYC locally.
     *
     * @param customerId Our customer ID
     * @param userId     External ID (Choice userId)
     * @param params     Onboarding params per Choice API (must not include app PIN)
     * @param profile    Captured KYC profile for admin display and audit
     * @param username   App login username
     * @param pin        App login 4-digit PIN
     * @return Choice onboardingRequestId if success
     */
    @Transactional
    public KycSubmitOutcome submitOnboarding(Long customerId, String userId, Map<String, Object> params,
                                   KycProfileCommand profile, String username, String pin,
                                   String biometricSessionId, String diditSessionId) {
        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found", HttpStatus.NOT_FOUND));
        if (CUSTOMER_STATUS_DEACTIVATED.equals(customer.getStatus())) {
            throw new BusinessException("CUSTOMER_DEACTIVATED",
                    "This account has been deactivated. Contact support.", HttpStatus.FORBIDDEN);
        }

        KycBiometricSession bioSession = null;
        KycDiditSession diditSession = null;
        String resolvedDiditId = resolveDiditSessionId(customerId, diditSessionId, biometricSessionId);
        if (resolvedDiditId != null) {
            if (diditFacade == null) {
                throw new BusinessException("SERVICE_UNAVAILABLE", "Didit service unavailable", HttpStatus.SERVICE_UNAVAILABLE);
            }
            diditSession = diditFacade.requireApprovedForSubmit(customerId, resolvedDiditId);
            LoggingMdc.put(LoggingMdcKeys.BIOMETRIC_SESSION_ID, diditSession.getDiditSessionId());
            hydratePhotosFromDiditSession(params, diditSession);
        } else {
            boolean biometricRequired = biometricProperties != null && biometricProperties.isRequired();
            if (biometricRequired) {
                if (biometricFacade == null) {
                    throw new BusinessException("SERVICE_UNAVAILABLE", "Biometric service unavailable", HttpStatus.SERVICE_UNAVAILABLE);
                }
                bioSession = biometricFacade.requireReadyForSubmit(customerId, biometricSessionId);
                LoggingMdc.put(LoggingMdcKeys.BIOMETRIC_SESSION_ID, bioSession.getPublicId());
                hydratePhotosFromSession(params, bioSession);
            } else if (biometricSessionId != null && !biometricSessionId.isBlank() && biometricFacade != null) {
                bioSession = biometricFacade.requireReadyForSubmit(customerId, biometricSessionId);
                LoggingMdc.put(LoggingMdcKeys.BIOMETRIC_SESSION_ID, bioSession.getPublicId());
                hydratePhotosFromSession(params, bioSession);
            }
        }

        boolean allowOverwrite = isRejectedKycRetryEligible(customerId);
        onboardingCredentialsService.ensureCredentialsForSubmit(customer, username, pin, allowOverwrite);

        if (profile != null) {
            syncCustomerProfile(customer, profile);
        }

        if (allowOverwrite && CUSTOMER_STATUS_SUSPENDED.equals(customer.getStatus())) {
            customer.setStatus(CUSTOMER_STATUS_ACTIVE);
            customerRepository.save(customer);
        }

        ChoiceBankResponse response = bankingProvider.post(PATH_SUBMIT_EASY_ONBOARDING, params);
        choiceAssessor.requireSuccess(response, PATH_SUBMIT_EASY_ONBOARDING);
        String onboardingRequestId = extractOnboardingRequestId(response.getData());
        if (onboardingRequestId == null) {
            throw new BusinessException("INVALID_RESPONSE", "No onboardingRequestId in response", HttpStatus.BAD_GATEWAY);
        }

        KycVerification kyc = new KycVerification();
        kyc.setCustomerId(customerId);
        kyc.setChoiceOnboardingRequestId(onboardingRequestId);
        LoggingMdc.put(LoggingMdcKeys.ONBOARDING_REQUEST_ID, onboardingRequestId);
        LoggingMdc.put(LoggingMdcKeys.LABELS_FLOW, "kyc_submit");
        kyc.setStatus(STATUS_SUBMITTED);
        if (profile != null) {
            applyKycProfile(kyc, profile);
        }
        if (bioSession != null) {
            kyc.setBiometricSessionId(bioSession.getId());
            kyc.setIdFrontUrl(bioSession.getIdFrontUrl());
            kyc.setIdBackUrl(bioSession.getIdBackUrl());
            kyc.setIdPortraitUrl(bioSession.getIdPortraitUrl());
            kyc.setSelfieUrl(bioSession.getSelfieUrl());
        } else if (diditSession != null) {
            kyc.setIdFrontUrl(diditSession.getIdFrontUrl());
            kyc.setIdBackUrl(diditSession.getIdBackUrl());
            kyc.setIdPortraitUrl(diditSession.getIdPortraitUrl());
            kyc.setSelfieUrl(diditSession.getSelfieUrl());
        }
        kycRepository.save(kyc);
        if (bioSession != null && biometricFacade != null) {
            biometricFacade.markSubmitted(bioSession, kyc.getId());
        }
        if (diditSession != null && diditFacade != null) {
            diditFacade.markSubmitted(diditSession, kyc.getId());
        }
        String activityType = allowOverwrite ? "KYC_RESUBMITTED" : "KYC_SUBMITTED";
        activityRecorder.record(customerId, activityType, "KYC", onboardingRequestId);
        log.info("Onboarding submitted: customerId={} onboardingRequestId={} resubmit={} biometricSession={} diditSession={}",
                customerId, onboardingRequestId, allowOverwrite,
                bioSession != null ? bioSession.getPublicId() : null,
                diditSession != null ? diditSession.getDiditSessionId() : null);
        return new KycSubmitOutcome(onboardingRequestId, response.getMsg());
    }

    /**
     * Prefers explicit diditSessionId; else treats biometricSessionId as Didit id when a local Didit row exists.
     */
    private String resolveDiditSessionId(Long customerId, String diditSessionId, String biometricSessionId) {
        if (diditSessionId != null && !diditSessionId.isBlank()) {
            return diditSessionId.trim();
        }
        if (biometricSessionId != null && !biometricSessionId.isBlank() && diditFacade != null
                && diditFacade.findOwnedOrNull(customerId, biometricSessionId) != null) {
            return biometricSessionId.trim();
        }
        return null;
    }

    /**
     * Fills missing Choice photo params from stored biometric media (override wins when body present).
     */
    private void hydratePhotosFromSession(Map<String, Object> params, KycBiometricSession session) {
        if (isBlankParam(params.get("frontSidePhoto")) && session.getIdFrontUrl() != null) {
            params.put("frontSidePhoto", biometricFacade.loadMediaAsBase64(session.getIdFrontUrl()));
        }
        if (isBlankParam(params.get("selfiePhoto")) && session.getSelfieUrl() != null) {
            params.put("selfiePhoto", biometricFacade.loadMediaAsBase64(session.getSelfieUrl()));
        }
        if (isBlankParam(params.get("backSidePhoto")) && session.getIdBackUrl() != null) {
            params.put("backSidePhoto", biometricFacade.loadMediaAsBase64(session.getIdBackUrl()));
        }
    }

    /**
     * Fills missing Choice photos from Didit-downloaded media stored on VycePay (Option A).
     */
    private void hydratePhotosFromDiditSession(Map<String, Object> params, KycDiditSession session) {
        if (isBlankParam(params.get("frontSidePhoto")) && session.getIdFrontUrl() != null) {
            params.put("frontSidePhoto", diditFacade.loadMediaAsBase64(session.getIdFrontUrl()));
        }
        if (isBlankParam(params.get("selfiePhoto")) && session.getSelfieUrl() != null) {
            params.put("selfiePhoto", diditFacade.loadMediaAsBase64(session.getSelfieUrl()));
        }
        if (isBlankParam(params.get("backSidePhoto")) && session.getIdBackUrl() != null) {
            params.put("backSidePhoto", diditFacade.loadMediaAsBase64(session.getIdBackUrl()));
        }
    }

    private static boolean isBlankParam(Object value) {
        return value == null || String.valueOf(value).isBlank();
    }

    /**
     * Rejected KYC retry: latest verification is REJECTED and customer never approved.
     */
    private boolean isRejectedKycRetryEligible(Long customerId) {
        if (kycRepository.existsByCustomerIdAndStatus(customerId, STATUS_APPROVED)) {
            return false;
        }
        List<KycVerification> list = kycRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
        if (list.isEmpty()) {
            return false;
        }
        return KycDisplayStatus.fromRawStatus(list.get(0).getStatus()) == KycDisplayStatus.REJECTED;
    }

    private void syncCustomerProfile(Customer customer, KycProfileCommand profile) {
        if (hasText(profile.firstName())) {
            customer.setFirstName(profile.firstName().trim());
        }
        if (hasText(profile.lastName())) {
            customer.setLastName(profile.lastName().trim());
        }
        if (hasText(profile.email())) {
            customer.setEmail(profile.email().trim());
        }
        customerRepository.save(customer);
    }

    private void applyKycProfile(KycVerification kyc, KycProfileCommand profile) {
        kyc.setIdType(hasText(profile.idType()) ? profile.idType().trim() : "101");
        if (hasText(profile.idNumber())) {
            String idNumber = profile.idNumber().trim();
            kyc.setIdNumber(encryptionPort != null ? encryptionPort.encrypt(idNumber) : idNumber);
        }
        if (hasText(profile.middleName())) {
            kyc.setMiddleName(profile.middleName().trim());
        }
        if (hasText(profile.birthday())) {
            try {
                kyc.setBirthday(LocalDate.parse(profile.birthday().trim()));
            } catch (Exception e) {
                log.warn("Invalid birthday format for customerId={}: {}", kyc.getCustomerId(), profile.birthday());
            }
        }
        if (profile.gender() != null) {
            kyc.setGender(normalizeGender(profile.gender()));
        }
        if (hasText(profile.address())) {
            kyc.setAddress(profile.address().trim());
        }
        if (hasText(profile.kraPin())) {
            kyc.setKraPin(profile.kraPin().trim());
        }
    }

    private int normalizeGender(Integer gender) {
        if (gender == null || gender == 1) {
            return 1;
        }
        return 0;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Sends OTP via Choice Bank for onboarding or transaction.
     *
     * @return Choice {@code msg} for customer display
     */
    public String sendOtp(String businessId, String otpType) {
        Map<String, Object> params = Map.of("businessId", businessId, "otpType", otpType);
        return choiceAssessor.requireSuccessResult(
                bankingProvider.post(PATH_SEND_OTP, params), PATH_SEND_OTP).msg();
    }

    /**
     * Resends OTP via Choice Bank (common/resendOtp). Use when initial OTP expired or not received.
     *
     * @return Choice {@code msg} for customer display
     */
    public String resendOtp(String businessId, String otpType) {
        Map<String, Object> params = Map.of("businessId", businessId, "otpType", otpType);
        return choiceAssessor.requireSuccessResult(
                bankingProvider.post(PATH_RESEND_OTP, params), PATH_RESEND_OTP).msg();
    }

    /**
     * Confirms OTP via Choice Bank.
     *
     * @return Choice {@code msg} for customer display
     */
    public String confirmOtp(String businessId, String otpCode) {
        Map<String, Object> params = Map.of("businessId", businessId, "otpCode", otpCode);
        ChoiceBankResult result = choiceAssessor.requireSuccessResult(
                bankingProvider.post(PATH_CONFIRM_OPERATION, params), PATH_CONFIRM_OPERATION);
        return result.msg();
    }

    /**
     * Polls Choice Bank for onboarding status.
     */
    public ChoiceBankResult getOnboardingStatus(String onboardingRequestId) {
        Map<String, Object> params = Map.of("onboardingRequestId", onboardingRequestId);
        ChoiceBankResponse response = bankingProvider.post(PATH_GET_ONBOARDING_STATUS, params);
        return choiceAssessor.requireSuccessResult(response, PATH_GET_ONBOARDING_STATUS);
    }

    @SuppressWarnings("unchecked")
    private String extractOnboardingRequestId(Object data) {
        if (data instanceof Map) {
            Object id = ((Map<String, Object>) data).get("onboardingRequestId");
            return id != null ? id.toString() : null;
        }
        return null;
    }
}
