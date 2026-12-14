package com.vycepay.kyc.api.v1;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vycepay.kyc.api.v1.dto.KycStatusResponse;
import com.vycepay.kyc.api.v1.dto.KycSubmitRequest;
import com.vycepay.kyc.application.KycSubmitOutcome;
import com.vycepay.kyc.application.dto.KycProfileCommand;
import com.vycepay.kyc.application.facade.KycOnboardingFacade;
import com.vycepay.kyc.application.facade.KycBiometricFacade;
import com.vycepay.kyc.domain.model.biometric.KycBiometricSession;
import com.vycepay.kyc.domain.model.Customer;
import com.vycepay.kyc.domain.model.KycVerification;
import com.vycepay.kyc.infrastructure.persistence.CustomerRepository;
import com.vycepay.kyc.infrastructure.persistence.KycVerificationRepository;
import com.vycepay.common.api.ApiSuccessResponse;
import com.vycepay.common.api.ApiSuccessResponses;
import com.vycepay.common.choicebank.errors.ChoiceCustomerMessage;
import com.vycepay.common.exception.BusinessException;
import org.springframework.http.HttpStatus;

/**
 * KYC API: status and submit.
 * All endpoints require customer context (externalId from JWT - passed as header for now).
 */
@RestController
@RequestMapping("/api/v1/kyc")
public class KycController {

    private final KycOnboardingFacade kycFacade;
    private final CustomerRepository customerRepository;
    private final KycVerificationRepository kycRepository;
    private final KycBiometricFacade biometricFacade;

    public KycController(@Autowired(required = false) KycOnboardingFacade kycFacade,
                         CustomerRepository customerRepository,
                         KycVerificationRepository kycRepository,
                         @Autowired(required = false) KycBiometricFacade biometricFacade) {
        this.kycFacade = kycFacade; // null when Choice Bank not configured
        this.customerRepository = customerRepository;
        this.kycRepository = kycRepository;
        this.biometricFacade = biometricFacade;
    }

    /**
     * Returns latest KYC status for customer.
     *
     * @param XCustomerId Header with customer external ID (from JWT in production)
     */
    @GetMapping("/status")
    public ResponseEntity<KycStatusResponse> getStatus(@RequestHeader("X-Customer-Id") String externalId) {
        Customer customer = customerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found", HttpStatus.NOT_FOUND));
        List<KycVerification> list = kycRepository.findByCustomerIdOrderByCreatedAtDesc(customer.getId());
        if (list.isEmpty()) {
            KycStatusResponse empty = new KycStatusResponse("NOT_STARTED", null, null);
            attachBiometric(empty, customer.getId());
            return ResponseEntity.ok(empty);
        }
        KycVerification latest = list.get(0);
        KycStatusResponse resp = new KycStatusResponse(
                latest.getStatus(),
                latest.getChoiceOnboardingRequestId(),
                latest.getChoiceAccountId());
        attachBiometric(resp, customer.getId());
        return ResponseEntity.ok(resp);
    }

    private void attachBiometric(KycStatusResponse resp, Long customerId) {
        if (biometricFacade == null) {
            return;
        }
        KycBiometricSession session = biometricFacade.findActiveForCustomer(customerId);
        if (session == null) {
            return;
        }
        resp.setBiometricSessionId(session.getPublicId());
        resp.setBiometricStatus(session.getStatus().name());
        resp.setBiometricCanSubmit(
                session.getStatus() == com.vycepay.kyc.domain.model.biometric.BiometricSessionStatus.READY_TO_SUBMIT);
    }

    /**
     * Submits KYC to Choice Bank and sets app username/PIN in the same request.
     * Triggers async flow; OTP must be confirmed separately.
     */
    @PostMapping("/submit")
    public ResponseEntity<KycStatusResponse> submit(
            @RequestHeader("X-Customer-Id") String externalId,
            @RequestBody KycSubmitRequest request) {
        if (kycFacade == null) {
            return ResponseEntity.status(503).build();
        }
        Customer customer = customerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found", HttpStatus.NOT_FOUND));
        var params = request.toChoiceParams(externalId);
        KycProfileCommand profile = new KycProfileCommand(
                request.getFirstName(),
                request.getMiddleName(),
                request.getLastName(),
                request.getBirthday(),
                request.getGender(),
                request.getIdType(),
                request.getIdNumber(),
                request.getAddress(),
                request.getKraPin(),
                request.getEmail());
        // Passes diditSessionId for Didit KYC path (mobile MD); biometricSessionId remains legacy.
        KycSubmitOutcome outcome = kycFacade.submitOnboarding(
                customer.getId(), externalId, params, profile,
                request.getUsername(), request.getPin(),
                request.getBiometricSessionId(),
                request.getDiditSessionId());
        return ResponseEntity.ok(new KycStatusResponse("1", outcome.onboardingRequestId(), null,
                ChoiceCustomerMessage.prefer(outcome.choiceMsg(), null)));
    }

    /**
     * Sends OTP for KYC confirmation.
     */
    @PostMapping("/send-otp")
    public ResponseEntity<ApiSuccessResponse<Void>> sendOtp(
            @RequestHeader("X-Customer-Id") String externalId,
            @RequestParam String onboardingRequestId) {
        if (kycFacade == null) {
            throw new BusinessException("SERVICE_UNAVAILABLE", "KYC service is not configured.", HttpStatus.SERVICE_UNAVAILABLE);
        }
        String choiceMsg = kycFacade.sendOtp(onboardingRequestId, "SMS");
        return ResponseEntity.ok(ApiSuccessResponses.ok("KYC_OTP_SENT",
                ChoiceCustomerMessage.prefer(choiceMsg, "KYC OTP sent successfully.")));
    }

    /**
     * Resends OTP for KYC (Choice Bank common/resendOtp).
     */
    @PostMapping("/resend-otp")
    public ResponseEntity<ApiSuccessResponse<Void>> resendOtp(
            @RequestHeader("X-Customer-Id") String externalId,
            @RequestParam String onboardingRequestId,
            @RequestParam(defaultValue = "SMS") String otpType) {
        if (kycFacade == null) {
            throw new BusinessException("SERVICE_UNAVAILABLE", "KYC service is not configured.", HttpStatus.SERVICE_UNAVAILABLE);
        }
        Customer customer = customerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found", HttpStatus.NOT_FOUND));
        KycVerification kyc = kycRepository.findByChoiceOnboardingRequestId(onboardingRequestId)
                .orElseThrow(() -> new BusinessException("KYC_NOT_FOUND", "Onboarding request not found", HttpStatus.NOT_FOUND));
        if (!kyc.getCustomerId().equals(customer.getId())) {
            throw new BusinessException("FORBIDDEN", "Onboarding request does not belong to this customer", HttpStatus.FORBIDDEN);
        }
        String choiceMsg = kycFacade.resendOtp(onboardingRequestId, otpType);
        return ResponseEntity.ok(ApiSuccessResponses.ok("KYC_OTP_RESENT",
                ChoiceCustomerMessage.prefer(choiceMsg, "KYC OTP resent successfully.")));
    }

    /**
     * Confirms OTP for KYC. Requires X-Customer-Id; onboardingRequestId must belong to this customer.
     */
    @PostMapping("/confirm-otp")
    public ResponseEntity<ApiSuccessResponse<Void>> confirmOtp(
            @RequestHeader("X-Customer-Id") String externalId,
            @RequestParam String onboardingRequestId,
            @RequestParam String otpCode) {
        if (kycFacade == null) {
            throw new BusinessException("SERVICE_UNAVAILABLE", "KYC service is not configured.", HttpStatus.SERVICE_UNAVAILABLE);
        }
        Customer customer = customerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found", HttpStatus.NOT_FOUND));
        KycVerification kyc = kycRepository.findByChoiceOnboardingRequestId(onboardingRequestId)
                .orElseThrow(() -> new BusinessException("KYC_NOT_FOUND", "Onboarding request not found", HttpStatus.NOT_FOUND));
        if (!kyc.getCustomerId().equals(customer.getId())) {
            throw new BusinessException("FORBIDDEN", "Onboarding request does not belong to this customer", HttpStatus.FORBIDDEN);
        }
        String choiceMsg = kycFacade.confirmOtp(onboardingRequestId, otpCode);
        return ResponseEntity.ok(ApiSuccessResponses.ok("KYC_OTP_CONFIRMED",
                ChoiceCustomerMessage.prefer(choiceMsg, "KYC OTP confirmed successfully.")));
    }
}
