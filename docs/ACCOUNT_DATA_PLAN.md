# Account export and deletion plan

This is an internal engineering proposal, not a privacy notice or a retention commitment. The persistent schema, accounts, and retention jobs are planned work, not current capabilities. Reconcile this inventory with the implemented schema and each storage provider before building either workflow. The [backend design](./POST_MVP_BACKEND_DESIGN.md) and [privacy guidelines](./PRIVACY_GUIDELINES.md) define the current privacy boundary.

## Data inventory and proposed treatment

Export only data attributable to the authenticated requester and approved for disclosure; omit or redact other people’s personal data and operational secrets. The table describes candidates, not a promise to include or retain them. A record can identify more than one person, so ownership alone is not sufficient to decide disclosure or deletion.

| Category and planned source | Export candidate | Deletion or anonymization candidate |
| --- | --- | --- |
| Account, contact, verification and profile (`users`, `user_profiles`) | Requester's profile, contact and verification status, excluding internal risk signals. | Disable account, remove or anonymize identifying fields; retain a minimal tombstone only if approved. |
| Sessions and sign-in challenges (`sessions`, `auth_challenges`) | Safe session metadata if approved; never tokens, hashes, one-time codes or delivery secrets. | Revoke all sessions and invalidate challenges immediately; purge records under an approved schedule. |
| Hosted events, public location, categories, payments and accessibility notes | Host's event content and approximate location. Private location and instructions require a separate host-ownership check and a protected export. | Hide or cancel active events, revoke attendee access, and remove or anonymize content according to approved rules. Assess references, cached copies and attachments. |
| Exact address, precise coordinates, gate/unit and private instructions (`event_private_locations`) | Only the requesting host's own protected event location after authorization; never another host's location obtained through an RSVP. | Remove protected data when approved; block reveal immediately on cancellation/deletion regardless of later retention. |
| RSVPs and visibility (`rsvps`) | Requester's own attendance status and timestamps; omit other attendees, private locations and host-only review notes. | Cancel attendance and revoke reveal access immediately; remove or de-identify records where permitted. |
| Photos and media (`event_photos`, object storage, derived thumbnails) | Requester's owned photos, captions and safe status where disclosure is approved; no storage keys or signed URLs in logs. | Remove originals, derivatives and references, subject to any approved safety hold and storage lifecycle. |
| Reports (`reports`) | Requester's submitted content and safe receipt/status only if approved; redact identities of other people and confidential review information. | Remove or de-identify reporter identity and free text where feasible; retain restricted safety evidence only under an approved policy. |
| Moderation actions and reviewer notes (`moderation_actions`) | No raw internal notes, reviewer identities, confidential sources or enforcement signals by default; review any safe summary. | Restrict access and minimize identifiers; any preservation, hold and eventual purge require approved policy. |
| Blocks (`blocks`) | Requester's own block choices if safe; never disclose who blocked the requester. | Evaluate both directions without notifying the other party or restoring an old RSVP or reveal grant. Retention and abuse-prevention needs require a decision. |
| Sensitive audit and reveal history (`sensitive_audit_logs`) | No raw audit metadata by default; consider only a reviewed requester-specific summary that exposes no other person's identity or location. | Minimize or de-identify actor/subject links where possible; access-controlled preservation and expiry require approved policy. |
| Conversations, messages and read state (planned #99) | Requester's contributed messages and safe conversation context subject to third-party review; exclude protected location and internal moderation metadata. | Revoke access immediately. Decide how to remove or anonymize authored content while protecting other participants and retained safety evidence. |
| Saved events, reminders, searches, local drafts and cached protected state | Requester's own saved choices and drafts when available; do not include cached locations of other hosts. | Clear server and device-held data on deletion or next synchronization, including exact-location and directions state. Document offline-device limitations. |
| Logs, support records, backups, exports and deletion tombstones | Include requester-specific support material only after review; exclude operational logs, secrets and third-party information by default. | Inventory all copies, limit access, expire derived exports, and apply approved backup expiration/restore procedures. Keep tombstones minimal and prevent restored backups from reactivating deleted access. |

## Proposed workflow and safeguards

1. Require a fresh authenticated request and appropriate identity verification before producing an export or initiating deletion. Rate-limit requests and avoid disclosing account existence to unauthenticated callers.
2. Produce exports asynchronously in a private, time-limited location; authorize each download, avoid sensitive material in logs and URLs, and expire both the artifact and its temporary copies. Decide format, verification, availability and notification channels before implementation.
3. Treat deletion as a recoverable, idempotent job with an internal status and audit trail that contains no address, token, message body or report detail. Design for retries, partial failures, concurrent edits and media-store failures.
4. At the access-closing transition, disable sign-in, revoke sessions and reveal grants, cancel the requester's RSVPs, close affected messaging, and hide or cancel hosted events according to approved product rules. Apply authorization checks server-side on every protected read; invalidate client caches without relying on the client for enforcement.
5. Process each approved data category and any derived copies. Record only minimal job progress and safety-hold references. Re-running the job must not restore data or access. A restore from backup must reapply deletion/tombstone state before serving traffic.
6. Confirm completion only after the approved processing and verification steps finish; distinguish retained records and inaccessible offline copies from data actually removed. Provide a controlled path for support and failed jobs without exposing protected data.

## Decisions required before implementation

- **Maintainer and counsel:** applicable rights, identity verification, response times, export scope and redactions; whether a safe audit or report summary is appropriate.
- **Maintainer and counsel:** retention periods, safety holds, lawful preservation and deletion/anonymization rules for each category, backups, logs, reports and audit records. No production duration is assumed here.
- **Product and safety:** treatment of active hosted events, other attendees, messages, blocks, shared photos and conflicts between deletion and abuse prevention; how to communicate resulting cancellations without revealing private data.
- **Security and operations:** storage, encryption, access controls, artifact expiration, trusted personnel, recovery and deletion reconciliation after backup restore.
- **Engineering:** map the final schema, queues, external storage and client caches to this inventory after #23–#30 and #99 land; identify any additional data and verify all processors and deletion paths.

## Implementation slices after decisions

Create focused implementation issues only after their behavior and policy prerequisites are approved. Candidate slices are an authenticated export job and protected download; account disable/session and grant revocation; per-category deletion/anonymization workers including media; backup restore reconciliation; and privacy regression tests plus operator runbooks. Each slice needs ownership checks, idempotency, failure recovery and tests for third-party disclosure and location leakage. Coordinate retention processing with #30 and messaging with #99; do not interpret this plan as authorization to choose unresolved policy or retention periods.
