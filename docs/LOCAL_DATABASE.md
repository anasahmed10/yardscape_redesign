# Local PostgreSQL migration runtime

The server still uses seeded, in-memory event repositories. This runtime prepares an external development PostgreSQL database with PostGIS for the upcoming schema work; it does not persist event data yet. Never use a production database or production credentials for local development.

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

On Windows use `gradlew.bat :server:migrateDatabase`. This command connects to the configured database and applies migrations from `server/src/main/resources/db/migration`. There are currently no schema migrations; the command verifies connectivity and Flyway configuration. The initial schema is tracked separately in issue #24. Once migrations exist, run the command twice to check that the second run applies no additional migrations.

Normal `:server:run` continues to use seeded data. Setting `YARDSCAPE_STORAGE_MODE=persistent` checks the database settings and then stops with a clear error: persistent event repositories are not implemented yet. An unknown storage mode also fails rather than silently falling back to seeded data. Migration is an explicit command and never runs automatically during seeded startup.
