package com.vycepay.common.kyc;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vycepay.common.exception.BusinessException;
import com.vycepay.common.kyc.dto.DiditDecision;
import com.vycepay.common.kyc.dto.DiditSessionCreated;
import com.vycepay.common.kyc.port.DiditPort;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.retry.Retry;

/**
 * Didit Verification HTTP adapter. Server-side only — never expose API key to mobile.
 * Callers: Spring bean via DiditClientConfig; used by KycDiditFacade.
 */
public class DiditApiAdapter implements DiditPort {

    private static final Logger log = LoggerFactory.getLogger(DiditApiAdapter.class);

    private final DiditProperties properties;
    private final RestTemplate apiClient;
    private final RestTemplate mediaClient;
    private final ObjectMapper objectMapper;
    private final CircuitBreaker circuitBreaker;
    private final Retry retry;

    public DiditApiAdapter(DiditProperties properties,
                           RestTemplate apiClient,
                           RestTemplate mediaClient,
                           ObjectMapper objectMapper,
                           CircuitBreaker circuitBreaker,
                           Retry retry) {
        this.properties = properties;
        this.apiClient = apiClient;
        this.mediaClient = mediaClient;
        this.objectMapper = objectMapper;
        this.circuitBreaker = circuitBreaker;
        this.retry = retry;
    }

    @Override
    public DiditSessionCreated createSession(String vendorData) {
        requireConfigured();
        String workflowId = properties.getWorkflowId().trim();
        Map<String, Object> body = new HashMap<>();
        body.put("workflow_id", workflowId);
        if (vendorData != null && !vendorData.isBlank()) {
            body.put("vendor_data", vendorData.trim());
        }
        final String jsonBody;
        try {
            jsonBody = objectMapper.writeValueAsString(body);
        } catch (Exception ex) {
            throw new BusinessException("DIDIT_SESSION_FAILED",
                    "Could not build Didit session request", HttpStatus.INTERNAL_SERVER_ERROR);
        }
        log.debug("Didit createSession workflowIdLen={} vendorDataPresent={} bodyLen={}",
                workflowId.length(), vendorData != null && !vendorData.isBlank(), jsonBody.length());
        JsonNode root = executeJson(() -> {
            HttpEntity<String> entity = new HttpEntity<>(jsonBody, jsonHeaders());
            ResponseEntity<String> response = apiClient.exchange(
                    base() + "/v3/session/", HttpMethod.POST, entity, String.class);
            return response.getBody();
        }, "DIDIT_SESSION_FAILED", "Could not create verification session");
        String sessionId = text(root, "session_id");
        String sessionToken = text(root, "session_token");
        if (sessionId == null || sessionId.isBlank() || sessionToken == null || sessionToken.isBlank()) {
            throw new BusinessException("DIDIT_SESSION_FAILED",
                    "Didit create session missing session_id/session_token", HttpStatus.BAD_GATEWAY);
        }
        return new DiditSessionCreated(
                sessionId,
                sessionToken,
                text(root, "status"),
                text(root, "workflow_id"),
                text(root, "vendor_data"),
                text(root, "url"),
                root.toString());
    }

    @Override
    public DiditDecision retrieveDecision(String sessionId) {
        requireConfigured();
        if (sessionId == null || sessionId.isBlank()) {
            throw new BusinessException("DIDIT_SESSION_NOT_FOUND", "Didit session id required", HttpStatus.BAD_REQUEST);
        }
        JsonNode root = executeJson(() -> {
            HttpEntity<Void> entity = new HttpEntity<>(jsonHeaders());
            ResponseEntity<String> response = apiClient.exchange(
                    base() + "/v3/session/" + sessionId.trim() + "/decision/",
                    HttpMethod.GET, entity, String.class);
            return response.getBody();
        }, "DIDIT_DECISION_FAILED", "Could not retrieve verification decision");

        JsonNode id = firstArrayItem(root, "id_verifications");
        JsonNode live = firstArrayItem(root, "liveness_checks");
        String status = text(root, "status");
        String message = firstWarningMessage(root);
        return new DiditDecision(
                text(root, "session_id") != null ? text(root, "session_id") : sessionId.trim(),
                status,
                normalizeStatus(status),
                text(root, "vendor_data"),
                text(root, "workflow_id"),
                text(id, "first_name"),
                text(id, "middle_name"),
                text(id, "last_name"),
                text(id, "date_of_birth"),
                text(id, "gender"),
                firstNonBlank(text(id, "document_number"), text(id, "personal_number")),
                text(id, "document_type"),
                firstNonBlank(text(id, "address"), text(id, "formatted_address")),
                firstNonBlank(text(id, "front_image"), text(id, "full_front_image")),
                firstNonBlank(text(id, "back_image"), text(id, "full_back_image")),
                text(id, "portrait_image"),
                text(live, "reference_image"),
                message,
                root.toString());
    }

    @Override
    public byte[] downloadMedia(String mediaUrl) {
        requireConfigured();
        if (mediaUrl == null || mediaUrl.isBlank()) {
            return new byte[0];
        }
        return decorate(() -> {
            try {
                HttpHeaders headers = new HttpHeaders();
                headers.set("x-api-key", properties.getApiKey());
                headers.setAccept(MediaType.parseMediaTypes("image/*,application/octet-stream,*/*"));
                ResponseEntity<byte[]> response = mediaClient.exchange(
                        mediaUrl, HttpMethod.GET, new HttpEntity<>(headers), byte[].class);
                byte[] body = response.getBody();
                return body != null ? body : new byte[0];
            } catch (RestClientResponseException ex) {
                log.warn("Didit media download failed status={} urlHost={}",
                        ex.getStatusCode().value(), hostOf(mediaUrl));
                throw new BusinessException("DIDIT_MEDIA_FAILED",
                        "Could not download Didit media", HttpStatus.BAD_GATEWAY);
            }
        });
    }

    private void requireConfigured() {
        if (!properties.hasApiKey()) {
            throw new BusinessException("DIDIT_NOT_CONFIGURED",
                    "Didit API key is not configured", HttpStatus.SERVICE_UNAVAILABLE);
        }
        if (properties.getWorkflowId() == null || properties.getWorkflowId().isBlank()) {
            throw new BusinessException("DIDIT_NOT_CONFIGURED",
                    "Didit workflow id is not configured", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private String base() {
        String b = properties.getBaseUrl();
        return b.endsWith("/") ? b.substring(0, b.length() - 1) : b;
    }

    private HttpHeaders jsonHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(MediaType.parseMediaTypes(MediaType.APPLICATION_JSON_VALUE));
        headers.set("x-api-key", properties.getApiKey());
        return headers;
    }

    private JsonNode executeJson(Supplier<String> call, String errorCode, String fallbackMessage) {
        String body = decorate(() -> {
            try {
                return call.get();
            } catch (RestClientResponseException ex) {
                log.warn("Didit API error status={} bodyPrefix={}",
                        ex.getStatusCode().value(),
                        truncate(ex.getResponseBodyAsString(), 200));
                String detail = extractDiditError(ex.getResponseBodyAsString());
                if (ex.getStatusCode().value() == 404) {
                    throw new BusinessException("DIDIT_SESSION_NOT_FOUND",
                            detail != null ? detail : "Didit session not found", HttpStatus.NOT_FOUND);
                }
                throw new BusinessException(errorCode,
                        detail != null ? detail : fallbackMessage, HttpStatus.BAD_GATEWAY);
            }
        });
        try {
            if (body == null || body.isBlank()) {
                throw new BusinessException(errorCode, fallbackMessage, HttpStatus.BAD_GATEWAY);
            }
            return objectMapper.readTree(body);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException(errorCode, fallbackMessage, HttpStatus.BAD_GATEWAY);
        }
    }

    private <T> T decorate(Supplier<T> supplier) {
        Supplier<T> decorated = supplier;
        if (circuitBreaker != null) {
            decorated = CircuitBreaker.decorateSupplier(circuitBreaker, decorated);
        }
        if (retry != null) {
            decorated = Retry.decorateSupplier(retry, decorated);
        }
        return decorated.get();
    }

    private static JsonNode firstArrayItem(JsonNode root, String field) {
        if (root == null || !root.has(field) || root.get(field).isNull()) {
            return null;
        }
        JsonNode node = root.get(field);
        if (node.isArray() && node.size() > 0) {
            return node.get(0);
        }
        return null;
    }

    private static String text(JsonNode node, String field) {
        if (node == null || field == null || !node.has(field) || node.get(field).isNull()) {
            return null;
        }
        String v = node.get(field).asText(null);
        return v != null && !v.isBlank() ? v : null;
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a;
        }
        if (b != null && !b.isBlank()) {
            return b;
        }
        return null;
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return "UNKNOWN";
        }
        return status.trim().toUpperCase().replace(' ', '_');
    }

    private static String firstWarningMessage(JsonNode root) {
        if (root == null) {
            return null;
        }
        for (String section : new String[]{"id_verifications", "liveness_checks", "face_matches"}) {
            JsonNode arr = root.get(section);
            if (arr == null || !arr.isArray()) {
                continue;
            }
            for (JsonNode item : arr) {
                JsonNode warnings = item.get("warnings");
                if (warnings == null || !warnings.isArray()) {
                    continue;
                }
                for (JsonNode w : warnings) {
                    String msg = text(w, "short_description");
                    if (msg == null) {
                        msg = text(w, "long_description");
                    }
                    if (msg != null) {
                        return msg;
                    }
                }
            }
        }
        JsonNode reviews = root.get("reviews");
        if (reviews != null && reviews.isArray() && reviews.size() > 0) {
            return text(reviews.get(0), "comment");
        }
        return null;
    }

    private String extractDiditError(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(body);
            if (node.has("detail")) {
                JsonNode detail = node.get("detail");
                if (detail.isTextual()) {
                    return detail.asText();
                }
            }
            Iterator<String> names = node.fieldNames();
            if (names.hasNext()) {
                String field = names.next();
                JsonNode val = node.get(field);
                if (val != null && val.isTextual()) {
                    return field + ": " + val.asText();
                }
                if (val != null && val.isArray() && val.size() > 0 && val.get(0).isTextual()) {
                    return field + ": " + val.get(0).asText();
                }
            }
        } catch (Exception ignored) {
            // fall through
        }
        return truncate(body, 180);
    }

    private static String truncate(String s, int max) {
        if (s == null) {
            return null;
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static String hostOf(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (Exception e) {
            return "unknown";
        }
    }
}
