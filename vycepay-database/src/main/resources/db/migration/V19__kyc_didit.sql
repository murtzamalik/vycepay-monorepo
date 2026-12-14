-- Didit KYC sessions (Option A: store decision + media refs for Choice submit).
-- Callers: KycDiditFacade / KycDiditSession. Flyway after V18.
-- Schema: didit_session_id, status, OCR cache, media object keys, raw JSON audit.

CREATE TABLE kyc_didit_session (
  id                     BIGINT PRIMARY KEY AUTO_INCREMENT,
  customer_id            BIGINT NOT NULL,
  didit_session_id       CHAR(36) NOT NULL,
  vendor_data            VARCHAR(128) NULL,
  status                 VARCHAR(32) NOT NULL,
  workflow_id            CHAR(36) NULL,
  session_token_hint     VARCHAR(16) NULL,
  decision_message       VARCHAR(512) NULL,
  first_name             VARCHAR(128) NULL,
  middle_name            VARCHAR(128) NULL,
  last_name              VARCHAR(128) NULL,
  date_of_birth          VARCHAR(32) NULL,
  gender                 VARCHAR(32) NULL,
  id_number              VARCHAR(64) NULL,
  id_type                VARCHAR(16) NULL,
  address                VARCHAR(512) NULL,
  id_front_url           VARCHAR(512) NULL,
  id_back_url            VARCHAR(512) NULL,
  id_portrait_url        VARCHAR(512) NULL,
  selfie_url             VARCHAR(512) NULL,
  raw_create_json        JSON NULL,
  raw_decision_json      JSON NULL,
  kyc_verification_id    BIGINT NULL,
  created_at             TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at             TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_kyc_didit_session_id (didit_session_id),
  KEY idx_kyc_didit_customer_status (customer_id, status),
  CONSTRAINT fk_kyc_didit_session_customer FOREIGN KEY (customer_id) REFERENCES customer(id)
);
