# Production Privacy And Release Readiness

This is a planning checklist, not a launch authorization or a statement that a control is implemented. It applies before a production release or public collection of real user location data. The maintainer owns the go/no-go decision; qualified counsel must review the legal and privacy items called out below. See [agent rules](../AGENTS.md), [privacy guidelines](PRIVACY_GUIDELINES.md), and the [roadmap](ROADMAP.md).

For each gate, create focused follow-up issues, assign an owner, and attach evidence (test results, a runbook, an approved decision, or a review record). Record exceptions and unresolved dependencies; an unchecked item blocks launch until the responsible reviewer resolves it. Do not put secrets, private user data, or sensitive location details in issues or evidence.

## Privacy And Location Access

- [ ] Inventory personal and sensitive data by source, purpose, storage location, access role, sharing, and retention; include addresses, coordinates, access instructions, photos, messages, reports, RSVP records, device data, and logs. **Approval: maintainer and counsel.**
- [ ] Verify location information on public lists, details, search, map results, caches, screenshots, accessibility output, and errors is limited to approximate area; verify logs and analytics omit protected location data. Cover exact addresses, precise coordinates, instructions, phone numbers, and attendee lists in regression tests.
- [ ] Verify exact location is returned only through an authorized protected flow after an accepted RSVP or explicit valid grant. Test expiry, cancellation, RSVP cancellation, removal, revocation, blocking, and session loss against both server responses and rendered state.
- [ ] Verify host controls for hiding and cancelling events, limiting attendance, reviewing RSVPs, and revoking access; verify shopper cancellation, reporting, and blocking. Record any required limitations before launch.
- [ ] Review encryption in transit and at rest, key custody and rotation, backup access, and least-privilege access to private locations. Record the chosen controls and security review. **Approval: maintainer.**

## Legal And Policy

- [ ] Have qualified counsel review and the maintainer approve the Privacy Policy, Terms of Service, location-data disclosure, marketplace/prohibited-content policy, user safety guidance, and account deletion and retention language before publication or real-location collection.
- [ ] Review applicable jurisdictions, age eligibility, consent/disclosure placement, rights requests, incident notification obligations, and provider agreements with counsel; document decisions and required implementation tickets. **Approval: maintainer and counsel.**
- [ ] Confirm that in-app copy, store disclosures, actual data practices, retention behavior, and approved documents agree; preserve the approved versions and review record. **Approval: maintainer and counsel.**

## Retention, Export, And Deletion

- [ ] Define and approve a retention schedule and deletion or anonymization trigger for accounts, sessions, event and location data, RSVPs, photos, messages, reports, moderation records, reveal audits, backups, and operational logs. Document holds, exceptions, and backup expiry separately. **Approval: maintainer and counsel.**
- [ ] Implement and test account export and deletion requests, identity verification, status tracking, retries, and support escalation. Verify access is revoked and applicable primary data, media, caches, and downstream copies are deleted or anonymized according to the approved schedule.
- [ ] Implement and test scheduled cleanup for expired access, ended events, temporary credentials, and retained sensitive records; monitor failures and document a safe retry procedure. Test restore from backup without silently reactivating deleted data or expired access.
- [ ] Document a rights-request intake and response process, including accountable owner, approved response targets, exception handling, and minimal audit evidence. **Approval: maintainer and counsel.**

## Safety, Moderation, And Support

- [ ] Implement and test rate limits for event creation, search, RSVP, location reveal, reports, messaging, and uploads; validate abuse handling and safe error responses.
- [ ] Establish report intake, triage, reviewer assignment, escalation, event hide/cancel, account action, appeal, and incident response procedures. Test that reports and block relationships are not disclosed to unauthorized users.
- [ ] Assign support and moderation coverage, escalation contacts, access reviews, and a procedure for safety emergencies; exercise a representative report through closure with fake data.
- [ ] Define and exercise a security incident process covering containment, evidence preservation, access revocation, communication decisions, and recovery. **Approval: maintainer; counsel reviews notification obligations.**

## Observability And Administration

- [ ] Define structured operational events and alerts for availability, failures, queues, retention jobs, and access-denial spikes. Verify logs, traces, and alert payloads omit tokens, exact locations, private messages, and report contents.
- [ ] Audit allowed and denied sensitive location access and administrative actions with minimal metadata; restrict access, test audit integrity and retention, and rehearse investigation without exposing unnecessary data.
- [ ] Define named admin roles, least-privilege permissions, strong authentication, provisioning and removal, periodic access review, and audited sensitive actions. Test unauthorized access and emergency access procedures. **Approval: maintainer.**
- [ ] Review any proposed analytics and crash reporting before enabling them: data inventory, SDK and provider behavior, consent/disclosure, redaction, retention, access controls, and opt-out requirements. Test that location, credentials, and private content are excluded. **Approval: maintainer and counsel; paid services require separate maintainer approval.**

## Release And Store Gates

- [ ] Separate development, test, and production environments and access; keep production credentials, signing keys, database URLs, and recovery material out of source control, test fixtures, logs, and CI artifacts. Test rotation and revocation procedures.
- [ ] Document production signing/key custody, authorized operators, recovery and rotation, artifact provenance, and release approvals; use an approved external secret-management mechanism. Do not add production signing to unattended debug/test CI. **Approval: maintainer before signing or deployment changes.**
- [ ] Review provider choices, map hosting and attribution, quotas, service terms, costs, and operational ownership. **Approval: maintainer before paid services or production vendor commitments.**
- [ ] Complete applicable Android, iOS, web, server, privacy, accessibility, and end-to-end validation, including the [platform validation matrix](PLATFORM_VALIDATION.md); record real-device coverage, known gaps, rollback criteria, and an owner for unresolved issues.
- [ ] Prepare store listings and disclosures against approved practices and counsel-reviewed text; verify support contact, deletion entry points, permissions, and review-account process. **Approval: maintainer and counsel before public legal/privacy commitments; maintainer before store deployment.**
- [ ] Rehearse deployment, migration, backup restore, monitoring, incident escalation, and rollback using non-production data. Record the release candidate, evidence links, accountable owners, outstanding exceptions, and explicit maintainer go/no-go decision.
