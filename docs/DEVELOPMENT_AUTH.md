# Development authentication foundation

This is a local test facility, not production authentication. It accepts only synthetic addresses under `.invalid`, stores fake deliveries in process memory, and never sends email. The default server does not enable the development auth routes. When explicitly enabled, the server binds to `127.0.0.1`, and a separate local key is required to read a fake delivery. Do not expose the server, use real accounts or addresses, or use this flow for a real-user pilot.

The existing seeded event routes are **mock APIs, not secured by this authentication foundation**. They still use caller-supplied IDs and fake data. Do not treat them as authenticated, connect them to real data, or expose them as a production location or host API. The opt-in persistent event mode uses session identity for protected reads and mutations, but remains development-only and lacks production safety controls.

## Local setup

Provision and migrate a disposable database as described in [local database setup](LOCAL_DATABASE.md), then enable auth in the same shell. Choose a new random local key; never commit or share it.

```shell
export YARDSCAPE_DEV_AUTH=enabled
export YARDSCAPE_DEV_AUTH_KEY="$(openssl rand -hex 32)"
./gradlew :server:run
```

The database settings are still required. `YARDSCAPE_STORAGE_MODE` defaults to `seeded`; set it to `persistent` for the authenticated local persistent event routes. Invalid configuration prevents startup. The fake mailbox is bounded and lost on restart; request a new challenge after a restart. Fake delivery is not proof of control of a real email address and does not verify the account.

## Local API contract

All mutation requests use URL-encoded form bodies, not query parameters. Responses and authentication errors use `Cache-Control: no-store`. Tokens and codes must never be logged, placed in URLs, or stored as plaintext. Do not include them in issue reports or screenshots.

1. `POST /auth/challenges` with `email` creates a ten-minute, single-use challenge and returns an opaque `challengeId`. Only valid `.invalid` addresses are accepted.
2. `GET /auth/dev/challenges/{challengeId}` with the `X-Yardscape-Dev-Key` header retrieves the fake delivery before expiry. This endpoint exists only when development auth is enabled.
3. `POST /auth/challenges/{challengeId}/consume` with `code` consumes the challenge and returns an access token and refresh token. A wrong, expired, or previously consumed code is rejected.
4. `GET /auth/me` with `Authorization: Bearer <access token>` resolves the user from the server-side session. Access expires after 15 minutes. Protected routes can use the server-side `authenticatedUser` helper instead of accepting caller-provided IDs.
5. `POST /auth/refresh` with `refreshToken` rotates both tokens, invalidating the previous access and refresh tokens. The session's absolute lifetime is seven days from creation.
6. `POST /auth/logout` with the current bearer access token revokes the session. Expired, disabled, deleted, and revoked sessions cannot authenticate or refresh.

Challenge codes and tokens have 256 bits of random entropy and only SHA-256 hashes are stored in PostgreSQL. The fake delivery key is held in process configuration and compared without a normal string equality check. This does not replace a production authentication security review.

Before any real-user rollout, review real delivery and verified account ownership, transport security, account enumeration and abuse/rate limits, session/device management, key custody, token storage on each client, CSRF and browser origin policy, audit and retention, privacy disclosures, account deletion, production database roles, and route authorization. These controls are not supplied by this local mock.
