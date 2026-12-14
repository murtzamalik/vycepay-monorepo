package com.vycepay.kyc.api.v1;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.vycepay.common.api.ApiSuccessResponse;
import com.vycepay.common.api.ApiSuccessResponses;
import com.vycepay.common.exception.BusinessException;
import com.vycepay.kyc.api.v1.dto.didit.CreateDiditSessionRequest;
import com.vycepay.kyc.application.facade.KycDiditFacade;
import com.vycepay.kyc.domain.model.Customer;
import com.vycepay.kyc.infrastructure.persistence.CustomerRepository;

/**
 * Mobile Didit KYC APIs. Never expose DIDIT_API_KEY to the app.
 * Endpoints: POST/GET /api/v1/kyc/didit/session — Android Didit SDK flow via BFF.
 */
@RestController
@RequestMapping("/api/v1/kyc/didit")
public class KycDiditController {

    private final KycDiditFacade diditFacade;
    private final CustomerRepository customerRepository;

    public KycDiditController(KycDiditFacade diditFacade, CustomerRepository customerRepository) {
        this.diditFacade = diditFacade;
        this.customerRepository = customerRepository;
    }

    /**
     * Creates a Didit Basic KYC session and returns sessionId + sessionToken for the SDK.
     */
    @PostMapping("/session")
    public ResponseEntity<ApiSuccessResponse<Map<String, Object>>> createSession(
            @RequestHeader("X-Customer-Id") String externalId,
            @RequestBody(required = false) CreateDiditSessionRequest request) {
        Customer customer = requireCustomer(externalId);
        String vendorData = request != null ? request.getVendorData() : null;
        Map<String, Object> data = diditFacade.createSession(customer.getId(), vendorData);
        return ResponseEntity.ok(ApiSuccessResponses.ok("OK", null, data));
    }

    /**
     * Returns mapped identity after SDK Approved (or current Didit status).
     */
    @GetMapping("/session/{sessionId}")
    public ResponseEntity<ApiSuccessResponse<Map<String, Object>>> getSession(
            @RequestHeader("X-Customer-Id") String externalId,
            @PathVariable String sessionId) {
        Customer customer = requireCustomer(externalId);
        Map<String, Object> data = diditFacade.getIdentity(customer.getId(), sessionId);
        return ResponseEntity.ok(ApiSuccessResponses.ok("OK", null, data));
    }

    private Customer requireCustomer(String externalId) {
        return customerRepository.findByExternalId(externalId)
                .orElseThrow(() -> new BusinessException("CUSTOMER_NOT_FOUND", "Customer not found", HttpStatus.NOT_FOUND));
    }
}
