# Local PostgreSQL migration runtime

The server defaults to seeded, in-memory events. An opt-in local development mode persists events and RSVPs in PostgreSQL/PostGIS. Never use a production database, production credentials, or real user data for this mode.

## Prerequisites

Provision a disposable local PostgreSQL instance with PostGIS installed and enabled in an empty development database. Use an account permitted to create Flyway's schema history table and apply the project's future migrations. Database provisioning and extension privileges depend on the local installation; consult its PostgreSQL/PostGIS instructions. No local database or credentials are required for seeded server use, ordinary server tests, or CI.

Set these environment variables in your shell (use your own local values; do not commit them. Flyway logs the JDBC URL, so user info and query parameters are rejected; supply credentials only through the separate variables):

| Variable | Value |
| --- | --- |
| `YARDSCAPE_DB_URL` | PostgreSQL JDBC URL of the form `jdbc:postgresql://<host>:<port>/<database>` |
| `YARDSCAPE_DB_USER` | Local database user |
| `YARDSCAPE_DB_PASSWORD` | Local database password |
| `YARDSCAPE_STORAGE_MODE` | Optional; defaults to `seeded` |

From the repository root, run:

```shell
./gradlew :server:migrateDatabase
```

On Windows use `gradlew.bat :server:migrateDatabase`. This command connects to the configured database and applies versioned migrations from `server/src/main/resources/db/migration`. Run the command twice to check that the second run applies no additional migrations. The first migration requires the PostGIS extension to be installed and enabled in the target database before it runs.

The initial schema separates approximate discovery locations from protected exact locations. The `public_event_previews` view is a narrow public projection, not an authorization mechanism. Repositories must validate that approximate coordinates are suitably coarse and must not place private information into public text. Production database roles, real authentication, audit access, and encryption remain follow-up work; do not use this schema with real user data until those controls are implemented and reviewed. RSVP visibility, private locations, reports, moderation notes, and sensitive audit metadata require restricted access.

The `PostgreSQL and PostGIS migration smoke` CI job uses an isolated disposable PostGIS service without production credentials. It applies migrations twice and checks the public projection, constraints, and spatial query using synthetic data.

For the opt-in, loopback-only fake authentication flow, see [development authentication](DEVELOPMENT_AUTH.md). It does not secure the seeded event APIs or provide production identity.

Normal `:server:run` continues to use seeded data. To use persistent mode, set `YARDSCAPE_STORAGE_MODE=persistent` along with the database settings and explicitly enable the loopback-only development auth described above. Persistent mode refuses to start without that authentication, and an unknown storage mode fails rather than silently falling back to seeded data. Migration is an explicit command and never runs automatically on startup.

Persistent public reads use only the public projection; authenticated RSVP, reveal, host edit, cancellation, and host listing derive identity from the session. RSVP auto-accept remains a testing shortcut; existing revoked or cancelled grants cannot be reopened by submitting again. Host draft creation and updates currently cover the existing MVP title/description interface only. There is no persistent publish or protected-location editor in this ticket; use synthetic database fixtures to exercise published events until those workflows are implemented. Do not put protected addresses or personal data in public titles or descriptions. The app still uses seeded data until the separate client-integration tickets land.

In persistent mode, every location endpoint attempt records an allowed or safe denial action in `sensitive_audit_logs`, including unauthenticated and unavailable-location attempts. Each row contains an internal random request ID and, when available, the actor and event IDs; it contains no address, coordinates, tokens, request body, or user-agent details. The decision, audit write, and protected read share a transaction, so a failed audit write fails the reveal closed. Audit rows are server-only; no audit-reading API is exposed. Retention, restricted production database roles, operational monitoring, and audit review remain follow-up work. Seeded mock mode does not write persistent audit rows and must use fake data only.
