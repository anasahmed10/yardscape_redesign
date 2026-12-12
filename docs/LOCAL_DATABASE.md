# Local PostgreSQL migration runtime

The server still uses seeded, in-memory event repositories. This runtime applies the initial schema to an external development PostgreSQL database with PostGIS; it does not persist event data yet. Never use a production database or production credentials for local development.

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

The initial schema separates approximate discovery locations from protected exact locations. The `public_event_previews` view is a narrow public projection, not an authorization mechanism. Repositories must validate that approximate coordinates are suitably coarse and must not place private information into public text. Database roles, protected reads, authentication, audit access, and encryption remain follow-up work; do not use this schema with real user data until those controls are implemented and reviewed. RSVP visibility, private locations, reports, moderation notes, and sensitive audit metadata require restricted access.

The `PostgreSQL and PostGIS migration smoke` CI job uses an isolated disposable PostGIS service without production credentials. It applies migrations twice and checks the public projection, constraints, and spatial query using synthetic data.

For the opt-in, loopback-only fake authentication flow, see [development authentication](DEVELOPMENT_AUTH.md). It does not secure the seeded event APIs or provide production identity.

Normal `:server:run` continues to use seeded data. Setting `YARDSCAPE_STORAGE_MODE=persistent` checks the database settings and then stops with a clear error: persistent event repositories are not implemented yet. An unknown storage mode also fails rather than silently falling back to seeded data. Migration is an explicit command and never runs automatically during seeded startup.
