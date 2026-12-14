package com.vycepay.common.kyc;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Didit Verification API settings. API key must stay server-side only.
 */
@ConfigurationProperties(prefix = "vycepay.kyc.didit")
public class DiditProperties {

    /**
     * When false, Didit beans are not registered.
     */
    private boolean enabled = true;

    /**
     * Didit API key ({@code x-api-key}). From {@code DIDIT_API_KEY}.
     */
    private String apiKey = "";

    /**
     * Base URL without trailing slash.
     */
    private String baseUrl = "https://verification.didit.me";

    /**
     * Published Basic KYC workflow id.
     */
    private String workflowId = "d0ed06ce-14f2-4cd0-a7a1-0348b94291d6";

    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 30000;
    private int mediaReadTimeoutMs = 60000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getWorkflowId() {
        return workflowId;
    }

    public void setWorkflowId(String workflowId) {
        this.workflowId = workflowId;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public int getMediaReadTimeoutMs() {
        return mediaReadTimeoutMs;
    }

    public void setMediaReadTimeoutMs(int mediaReadTimeoutMs) {
        this.mediaReadTimeoutMs = mediaReadTimeoutMs;
    }

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }
}
