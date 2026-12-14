# VycePay × Didit KYC — Backend API & Flow Spec

**Audience:** BFF / backend + mobile  
**Client:** Android VycePay (iOS to follow same contract)  
**Base URL:** same mobile BFF (`/api/v1/`)  
**Auth:** `Authorization: Bearer <JWT>` (after register OTP)  
**Secret:** `DIDIT_API_KEY` lives **only** on BFF/kyc — never in the mobile app  

**Didit workflow (Published — Basic KYC):**  
`d0ed06ce-14f2-4cd0-a7a1-0348b94291d6`

Shorter checklist: [DIDIT_KYC_BACKEND_CHECKLIST.md](./DIDIT_KYC_BACKEND_CHECKLIST.md)  
**Mobile team confirm-this doc:** [DIDIT_KYC_MOBILE_API_CONTRACT.md](./DIDIT_KYC_MOBILE_API_CONTRACT.md)

Callers: mobile Didit SDK flow + kyc-service controllers. User asked both MDs + local curl + push.

---

## 1. What changed vs old KYC

| Old (legacy) | New (Didit) |
|---|---|
| App CameraX → `kyc/biometric/sessions` → OCR / liveness / face-match | App opens **Didit SDK UI**; Didit runs OCR + document checks + face |
| Photos often base64 on submit | Photos may be **empty**; BFF resolves media from Didit using `diditSessionId` (Option A: download + store locally) |
| Selfie is a separate app screen | Selfie **skipped** after Didit Approved |

**Unchanged after Didit:** Personal → username/PIN → Review → `kyc/submit` → KYC OTP → Pending → Choice.

---

## 2. End-to-end flow

```
1. Register + OTP → JWT
2. POST /kyc/didit/session
3. BFF → Didit POST /v3/session/ (workflow_id + API key)
4. Mobile DiditSdk.startVerification(sessionToken)
5. On Approved → GET /kyc/didit/session/{sessionId}
6. BFF → Didit GET /v3/session/{id}/decision/ → map OCR + save images
7. Personal + credentials (no selfie)
8. POST /kyc/submit { diditSessionId, photos "" }
9. BFF verifies Approved, hydrates Choice photos from local media
10. send-otp / confirm-otp (existing)
```

---

## 3. Response envelope

```json
{
  "success": true,
  "code": "OK",
  "message": null,
  "requestId": "optional-trace-id",
  "data": { }
}
```

| HTTP | When |
|---|---|
| `200` | Success |
| `400` | Bad request |
| `401` | Missing/invalid JWT |
| `404` | Unknown / other-user `sessionId` |
| `409` | Didit not Approved / already used / media missing |
| `502` / `503` | Didit upstream / not configured |

---

## 4. API 1 — Create session

### `POST /api/v1/kyc/didit/session`

Request:
```json
{ "vendorData": "712345678" }
```

Success `data` (camelCase **and** snake_case):
```json
{
  "sessionId": "…",
  "sessionToken": "…",
  "session_id": "…",
  "session_token": "…"
}
```

Upstream:
```http
POST https://verification.didit.me/v3/session/
x-api-key: <DIDIT_API_KEY>
```
```json
{
  "workflow_id": "d0ed06ce-14f2-4cd0-a7a1-0348b94291d6",
  "vendor_data": "712345678"
}
```

BFF persists `{ customerId, diditSessionId, status: CREATED, vendorData, raw_create_json }`.

---

## 5. API 2 — Get identity

### `GET /api/v1/kyc/didit/session/{sessionId}`

Success `data` example:
```json
{
  "status": "APPROVED",
  "sessionId": "…",
  "firstName": "Amina",
  "middleName": "",
  "lastName": "Wanjiku",
  "dateOfBirth": "15/03/1994",
  "birthday": "15/03/1994",
  "gender": "Female",
  "idNumber": "12345678",
  "idType": "101",
  "address": "Nairobi",
  "email": null
}
```

| Field | Notes |
|---|---|
| `status` | `APPROVED` / `DECLINED` / `IN_REVIEW` / … |
| `dateOfBirth` | Prefer `DD/MM/YYYY` (Didit ISO converted) |
| `idType` | `101` National ID, `103` Passport |
| `gender` | `Male` / `Female` |

BFF also downloads Didit image URLs into VycePay media (`id_front`, `selfie`, …) when present.

---

## 6. API 3 — Submit (extended)

### `POST /api/v1/kyc/submit`

Add:
```json
{
  "diditSessionId": "<didit-session-id>",
  "biometricSessionId": "<same-id-or-legacy>",
  "frontSidePhoto": "",
  "backSidePhoto": "",
  "selfiePhoto": ""
}
```

Didit path logic:

1. Resolve Didit id (`diditSessionId`, or mirrored id if local Didit row exists)  
2. Reject if session already `SUBMITTED`  
3. Re-fetch Didit decision; require **Approved**  
4. Require stored front + selfie media  
5. Hydrate empty Choice photo params from local media  
6. Skip WeVipers biometric `READY_TO_SUBMIT` gate  
7. Existing credentials + Choice easy onboarding + OTP  

Suggested codes: `DIDIT_NOT_APPROVED`, `DIDIT_SESSION_NOT_FOUND`, `DIDIT_SESSION_ALREADY_USED`, `DIDIT_MEDIA_MISSING`, `DIDIT_SESSION_REQUIRED`.

---

## 7. Unchanged APIs

| Method | Path |
|---|---|
| `POST` | `/kyc/send-otp` |
| `POST` | `/kyc/resend-otp` |
| `POST` | `/kyc/confirm-otp` |
| `GET` | `/kyc/status` |

---

## 8. Env

| Config | Value |
|---|---|
| `DIDIT_API_KEY` | Didit console key |
| `DIDIT_WORKFLOW_ID` | `d0ed06ce-14f2-4cd0-a7a1-0348b94291d6` |
| `DIDIT_BASE_URL` | `https://verification.didit.me` (default) |
| `DIDIT_ENABLED` | `true` (default) |

---

## 9. Storage

Table `kyc_didit_session` (Flyway `V19__kyc_didit.sql`): customer binding, status, OCR cache, media object keys, raw create/decision JSON.

---

## 10. Ownership

| Layer | Owns |
|---|---|
| Didit portal | Workflow steps |
| BFF / kyc-service | API key, session create/retrieve, media, Choice mapping |
| Mobile | SDK UI, Personal/credentials/review, OTP screens |
