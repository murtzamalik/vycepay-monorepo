package com.vycepay.kyc.api.v1.dto.didit;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Body for {@code POST /api/v1/kyc/didit/session}. Callers: KycDiditController.
 */
@Schema(description = "Create Didit KYC session request")
public class CreateDiditSessionRequest {

    @Schema(description = "Optional correlation id (national mobile when known)")
    private String vendorData;

    public String getVendorData() {
        return vendorData;
    }

    public void setVendorData(String vendorData) {
        this.vendorData = vendorData;
    }
}
