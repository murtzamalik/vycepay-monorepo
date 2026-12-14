# Didit KYC — Mobile API contract (confirm before integrate)

**Audience:** Android / iOS mobile team  
**Purpose:** Confirm every URL, header, request body, and response before coding against Didit KYC.  
**Deploy:** Backend is merged; server deploy is separate (ops).  
**Secret rule:** Never put `DIDIT_API_KEY` in the app. App only talks to VycePay BFF.

Related:
- Short checklist: [DIDIT_KYC_BACKEND_CHECKLIST.md](./DIDIT_KYC_BACKEND_CHECKLIST.md)
- Backend detail: [DIDIT_KYC_BACKEND_API.md](./DIDIT_KYC_BACKEND_API.md)
- Legacy (non-Didit) KYC: [MOBILE_API_CONTRACT.md](./MOBILE_API_CONTRACT.md)

---

## Base URL

Use the **same mobile BFF base** you already use for auth/KYC (examples):

| Env | Example base |
|---|---|
| Local / staging | `https://<bff-host>` or `http://127.0.0.1:9080` / `:9090` |
| Production | your production BFF host |

All paths below are relative to that base and start with `/api/v1/`.

**Didit workflow (server-side only):** Basic KYC  
`d0ed06ce-14f2-4cd0-a7a1-0348b94291d6`

---

## Auth (all Didit + KYC APIs)

| Header | Required | Notes |
|---|---|---|
| `Authorization: Bearer <JWT>` | Yes (via BFF) | Same JWT after register / login OTP |
| `Content-Type: application/json` | Yes on POST bodies | |
| `X-Customer-Id` | Usually set by BFF from JWT | App does **not** need to invent this if BFF already injects it |

---

## Screen flow (mobile)

```
1. Register / login → JWT
2. POST /api/v1/kyc/didit/session
3. Open Didit SDK with sessionToken
4. On SDK Approved → GET /api/v1/kyc/didit/session/{sessionId}
5. Prefill Personal (edit + email required)
6. Username + PIN  (skip selfie screen)
7. Review → POST /api/v1/kyc/submit  (include diditSessionId; photos may be "")
8. Existing KYC OTP: send-otp → confirm-otp
9. Pending → Choice
```

**Do not** call `/api/v1/kyc/biometric/**` on the main Didit path.

---

## Common success envelope

```json
{
  "success": true,
  "code": "OK",
  "message": null,
  "requestId": "uuid-or-trace",
  "data": { }
}
```

Error envelope (shape may include `code` + `message`):

```json
{
  "code": "DIDIT_NOT_APPROVED",
  "message": "…customer-facing text…",
  "requestId": "…"
}
```

Show envelope `message` as-is (no client-side remapping).

---

## 1) Create Didit session

### URL

`POST /api/v1/kyc/didit/session`

### Request headers

```http
Authorization: Bearer <JWT>
Content-Type: application/json
```

### Request body

```json
{
  "vendorData": "712345678"
}
```

| Field | Type | Required | Notes |
|---|---|---|---|
| `vendorData` | string | No | Prefer national mobile / correlation id when known |

Empty body `{}` is also accepted.

### Success response (`200`)

```json
{
  "success": true,
  "code": "OK",
  "requestId": "f4c650aa-3b11-4514-90b7-2bbdc8d5fa5f",
  "data": {
    "sessionId": "64f8e2b0-ad8d-4a25-839d-c71c8b0ee894",
    "sessionToken": "uV5g5gLWUrKy",
    "session_id": "64f8e2b0-ad8d-4a25-839d-c71c8b0ee894",
    "session_token": "uV5g5gLWUrKy"
  }
}
```

| Field | Use |
|---|---|
| `sessionId` / `session_id` | Persist locally; pass to GET + submit |
| `sessionToken` / `session_token` | Pass **only** into Didit SDK `startVerification` |

Prefer camelCase (`sessionId`, `sessionToken`); snake_case is duplicated for SDK samples.

### Typical errors

| HTTP | `code` (examples) | When |
|---|---|---|
| `401` | auth | Missing/invalid JWT |
| `502` / `503` | `DIDIT_SESSION_FAILED` / `DIDIT_NOT_CONFIGURED` | Upstream Didit / server misconfig |

---

## 2) Get identity after SDK

### URL

`GET /api/v1/kyc/didit/session/{sessionId}`

### Path params

| Param | Notes |
|---|---|
| `sessionId` | Exact id from create response |

### Request headers

```http
Authorization: Bearer <JWT>
```

### Success response (`200`) — before user finishes Didit

```json
{
  "success": true,
  "code": "OK",
  "requestId": "…",
  "data": {
    "status": "CREATED",
    "sessionId": "64f8e2b0-ad8d-4a25-839d-c71c8b0ee894",
    "firstName": null,
    "middleName": "",
    "lastName": null,
    "dateOfBirth": null,
    "birthday": null,
    "gender": null,
    "idNumber": null,
    "documentNumber": null,
    "idType": "101",
    "documentKind": "101",
    "address": null,
    "email": null
  }
}
```

### Success response (`200`) — after Didit **Approved** (example)

```json
{
  "success": true,
  "code": "OK",
  "requestId": "…",
  "data": {
    "status": "APPROVED",
    "sessionId": "64f8e2b0-ad8d-4a25-839d-c71c8b0ee894",
    "firstName": "Amina",
    "middleName": "",
    "lastName": "Wanjiku",
    "dateOfBirth": "15/03/1994",
    "birthday": "15/03/1994",
    "gender": "Female",
    "idNumber": "12345678",
    "documentNumber": "12345678",
    "idType": "101",
    "documentKind": "101",
    "address": "Nairobi",
    "email": null,
    "message": null
  }
}
```

### `data` field map (prefill Personal)

| Field | Type | Mobile notes |
|---|---|---|
| `status` | string | Gate UI: wait until `APPROVED` before treating OCR as final |
| `sessionId` | string | Same Didit session |
| `firstName` | string\|null | Prefill |
| `middleName` | string | May be `""` |
| `lastName` | string\|null | Prefill |
| `dateOfBirth` / `birthday` | string\|null | **`DD/MM/YYYY`** from Didit path |
| `gender` | string\|null | **`Male` / `Female`** (string) — map to submit int below |
| `idNumber` / `documentNumber` | string\|null | Same value duplicated |
| `idType` / `documentKind` | string | `101` National ID, `103` Passport |
| `address` | string\|null | Prefill if present |
| `email` | null | Always collect email on Personal screen |
| `message` | string | Present only when Didit left a warning/message |

### Status values you may see

`CREATED` · `IN_PROGRESS` · `APPROVED` · `DECLINED` · `IN_REVIEW` · `EXPIRED` · `SUBMITTED` · `UNKNOWN`

### Typical errors

| HTTP | `code` | When |
|---|---|---|
| `404` | `DIDIT_SESSION_NOT_FOUND` | Unknown id / other customer |
| `401` | auth | Bad JWT |
| `502` | `DIDIT_DECISION_FAILED` | Didit upstream |

---

## 3) Submit KYC (Didit path)

### URL

`POST /api/v1/kyc/submit`

### Request headers

```http
Authorization: Bearer <JWT>
Content-Type: application/json
```

### Request body (Didit path)

```json
{
  "firstName": "Amina",
  "middleName": "",
  "lastName": "Wanjiku",
  "birthday": "1994-03-15",
  "gender": 0,
  "countryCode": "254",
  "mobile": "712345678",
  "idType": "101",
  "idNumber": "12345678",
  "address": "Nairobi",
  "email": "amina@example.com",
  "username": "amina_w",
  "pin": "1234",
  "diditSessionId": "64f8e2b0-ad8d-4a25-839d-c71c8b0ee894",
  "biometricSessionId": "64f8e2b0-ad8d-4a25-839d-c71c8b0ee894",
  "frontSidePhoto": "",
  "backSidePhoto": "",
  "selfiePhoto": ""
}
```

### Field rules (Didit)

| Field | Required | Notes |
|---|---|---|
| `diditSessionId` | **Yes (Didit path)** | From create / GET |
| `biometricSessionId` | Recommended | Mirror **same** `diditSessionId` for compatibility |
| `frontSidePhoto` / `selfiePhoto` | May be `""` | Server hydrates from Didit media (Option A) |
| `backSidePhoto` | Optional / `""` | |
| `username` | Yes | App login |
| `pin` | Yes | 4-digit app PIN |
| `email` | Yes (product) | Collect on Personal |
| `birthday` | Yes | Submit as **`YYYY-MM-DD`** (convert from GET `DD/MM/YYYY`) |
| `gender` | Yes | Submit as **int**: `0` = Female, `1` = Male |
| `idType` | Yes | `101` / `103` from GET |

### Mapping helpers (mobile)

| From GET identity | To submit body |
|---|---|
| `dateOfBirth` `15/03/1994` | `birthday` `1994-03-15` |
| `gender` `Female` | `gender` `0` |
| `gender` `Male` | `gender` `1` |
| `idType` `101`/`103` | same string |

### Backend checks on Didit submit

1. Session owned by this customer  
2. Didit status **Approved** (re-checked server-side)  
3. Front + selfie media available on server  
4. Rejects replay if already `SUBMITTED`  
5. Skips legacy WeVipers biometric gate  

### Typical Didit error codes

| `code` | Meaning |
|---|---|
| `DIDIT_NOT_APPROVED` | User must finish / pass Didit |
| `DIDIT_SESSION_NOT_FOUND` | Bad / foreign session id |
| `DIDIT_SESSION_ALREADY_USED` | Already submitted |
| `DIDIT_MEDIA_MISSING` | Server missing front/selfie from Didit |
| `DIDIT_SESSION_REQUIRED` | Didit path expected but id missing |

Success continues existing KYC OTP flow (`choiceOnboardingRequestId` etc. as today).

---

## 4) Unchanged APIs (after submit)

| Method | Path | Notes |
|---|---|---|
| `POST` | `/api/v1/kyc/send-otp?onboardingRequestId=<id>` | Existing |
| `POST` | `/api/v1/kyc/resend-otp?…` | Existing |
| `POST` | `/api/v1/kyc/confirm-otp?onboardingRequestId=<id>&otpCode=<code>` | Existing |
| `GET` | `/api/v1/kyc/status` | Existing `displayStatus` |

---

## 5) What mobile must NOT do

- Call Didit Verification API directly  
- Ship `DIDIT_API_KEY` / workflow id as a secret dependency in the app (workflow is server-owned)  
- Require CameraX / `/kyc/biometric/**` on the Didit happy path  
- Remap server `message` strings on the client  

---

## 6) Quick curls (BFF + JWT)

```bash
BASE=https://<bff-host>
TOKEN=<jwt>

# 1) Create
curl -sS -X POST "$BASE/api/v1/kyc/didit/session" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"vendorData":"712345678"}'

# 2) Get identity (after SDK Approved)
curl -sS "$BASE/api/v1/kyc/didit/session/$SESSION_ID" \
  -H "Authorization: Bearer $TOKEN"
```

Script: `scripts/curl-didit-kyc-local.sh`

---

## 7) Mobile confirmation checklist

Please confirm and tick:

- [ ] Base URL path is `/api/v1/kyc/didit/session` (POST) and `/api/v1/kyc/didit/session/{sessionId}` (GET)
- [ ] Create returns both `sessionId` + `sessionToken` (camelCase OK)
- [ ] SDK starts with `sessionToken` only; API key never in app
- [ ] After Approved, GET is used to prefill Personal
- [ ] DOB convert `DD/MM/YYYY` → submit `YYYY-MM-DD`
- [ ] Gender convert `Female`/`Male` → submit `0`/`1`
- [ ] Selfie screen skipped on Didit path
- [ ] Submit sends `diditSessionId` (+ mirrored `biometricSessionId`)
- [ ] Photos may be empty strings; server fills from Didit
- [ ] Existing send-otp / confirm-otp / status unchanged
- [ ] Declined / not-approved shows server `message` and blocks submit

**Owner sign-off (mobile):** _________________ **Date:** ________  
**Backend ready in repo:** yes (merged). **Server deploy:** by ops / you.
