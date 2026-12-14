# Didit KYC — Backend checklist (VycePay mobile)

**Audience:** BFF / backend  
**Mobile status:** Android opens **Didit SDK** for ID/passport + face liveness/match, then continues the existing VycePay onboarding graph.  
**Didit workflow:** **Basic KYC** (Published) — `d0ed06ce-14f2-4cd0-a7a1-0348b94291d6`  
**Do not** put `DIDIT_API_KEY` in the mobile app.

Related:
- Mobile confirmation contract: [DIDIT_KYC_MOBILE_API_CONTRACT.md](./DIDIT_KYC_MOBILE_API_CONTRACT.md)
- Full backend contract: [DIDIT_KYC_BACKEND_API.md](./DIDIT_KYC_BACKEND_API.md)

---

## Mobile flow (exact)

1. Register phone → OTP  
2. **`POST /api/v1/kyc/didit/session`** → `sessionId` + `sessionToken`  
3. App runs Didit UI (document OCR + face)  
4. On **Approved** → **`GET /api/v1/kyc/didit/session/{sessionId}`** → prefill Personal  
5. Personal details (email required)  
6. Set username + PIN *(selfie skipped — Didit already did face)*  
7. Review → **`POST /api/v1/kyc/submit`** with `diditSessionId` (+ mirrored `biometricSessionId`)  
8. KYC OTP → Pending → Choice  

Legacy CameraX / WeVipers `/kyc/biometric/**` remains but is **not** on the main Didit path.

---

## Endpoints

### 1) Create Didit session

`POST /api/v1/kyc/didit/session`  
**Auth:** Bearer JWT  

Request:
```json
{ "vendorData": "712345678" }
```

Response `data`:
```json
{
  "sessionId": "<didit-session-id>",
  "sessionToken": "<didit-session-token>",
  "session_id": "<didit-session-id>",
  "session_token": "<didit-session-token>"
}
```

BFF → Didit: `POST https://verification.didit.me/v3/session/` with `x-api-key`,  
`{ "workflow_id": "d0ed06ce-14f2-4cd0-a7a1-0348b94291d6", "vendor_data": "..." }`.

### 2) Fetch identity after Approved

`GET /api/v1/kyc/didit/session/{sessionId}`  

Response `data` includes `status` (`APPROVED` preferred), names, `dateOfBirth` (`DD/MM/YYYY`), `idNumber`, `idType` (`101`/`103`), `gender` (`Male`/`Female`).

BFF pulls Didit decision, maps OCR, and (Option A) downloads front/selfie images into VycePay media store.

### 3) KYC submit

`POST /api/v1/kyc/submit` with existing body **plus** `diditSessionId` (photos may be `""`).

Backend:

1. Accept `diditSessionId` (or Didit id mirrored in `biometricSessionId` when a local Didit row exists)  
2. Verify Didit **Approved** server-side  
3. Hydrate Choice photos from stored Didit media  
4. Skip legacy `/kyc/biometric/**` gate when Didit path is used  
5. Keep username/PIN/OTP/pending behaviour  

---

## Portal / env checklist

- [x] Basic KYC workflow **Published** (`d0ed06ce-…`)  
- [x] Workflow includes ID/passport + face liveness/match  
- [x] `DIDIT_API_KEY` in BFF/kyc env only  
- [x] `DIDIT_WORKFLOW_ID=d0ed06ce-14f2-4cd0-a7a1-0348b94291d6`  
- [ ] Kenya (or required countries) enabled in Didit portal as product requires  

---

## Acceptance tests

| # | Case | Expected |
|---|---|---|
| 1 | `POST kyc/didit/session` with valid JWT | 200 + non-empty `sessionId` + `sessionToken` |
| 2 | App opens Didit UI with token | ID scan + face complete |
| 3 | After Approved, `GET kyc/didit/session/{id}` | `status=APPROVED` + identity fields |
| 4 | Personal → credentials → review → submit with `diditSessionId` | Choice OTP path works |
| 5 | Didit Declined | Clear error; no successful submit |
| 6 | Submit without Didit / legacy biometric when required | Rejected with clear error |
| 7 | API key never in mobile traffic | Only BFF ↔️ Didit |

---

## Quick curls

```bash
curl -sS -X POST "$BASE/api/v1/kyc/didit/session" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"vendorData":"712345678"}'

curl -sS "$BASE/api/v1/kyc/didit/session/$SESSION_ID" \
  -H "Authorization: Bearer $TOKEN"
```
