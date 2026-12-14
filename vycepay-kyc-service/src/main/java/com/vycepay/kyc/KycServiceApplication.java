package com.vycepay.kyc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Import;

import com.vycepay.common.kyc.DiditClientConfig;

/**
 * VycePay KYC Service - onboarding, Choice Bank submit, KYC status.
 * Explicit {@link DiditClientConfig} import so DiditPort is available for KycDiditFacade.
 */
@SpringBootApplication
@ComponentScan(basePackages = "com.vycepay")
@Import(DiditClientConfig.class)
public class KycServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(KycServiceApplication.class, args);
    }
}
