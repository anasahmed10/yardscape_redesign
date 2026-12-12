package com.naslabs.yardscape

import org.flywaydb.core.Flyway

/** Local migration credentials are supplied by the environment, never application defaults. */
internal class DatabaseConfig(val url: String, val user: String, val password: String) {
    companion object {
        fun fromEnvironment(environment: Map<String, String>): DatabaseConfig {
            fun required(name: String): String = environment[name]?.takeIf { it.isNotBlank() }
                ?: throw IllegalArgumentException("Missing required database environment variable: $name")

            val url = required("YARDSCAPE_DB_URL")
            require(url.startsWith("jdbc:postgresql://") && url.none { it in "@?#" }) {
                "YARDSCAPE_DB_URL must be a PostgreSQL JDBC URL without credentials or query parameters"
            }
            return DatabaseConfig(url, required("YARDSCAPE_DB_USER"), required("YARDSCAPE_DB_PASSWORD"))
        }
    }
}

internal fun validateStorageMode(environment: Map<String, String>) {
    when (val mode = environment["YARDSCAPE_STORAGE_MODE"] ?: "seeded") {
        "seeded" -> Unit
        "persistent" -> {
            DatabaseConfig.fromEnvironment(environment)
            error("Persistent event repositories are not implemented yet; use YARDSCAPE_STORAGE_MODE=seeded")
        }
        else -> error("Unknown YARDSCAPE_STORAGE_MODE: $mode (expected seeded or persistent)")
    }
}

/** Run explicitly, never on a seeded server startup. */
fun main() {
    val database = DatabaseConfig.fromEnvironment(System.getenv())
    Flyway.configure()
        .dataSource(database.url, database.user, database.password)
        .locations("classpath:db/migration")
        .failOnMissingLocations(false)
        .load()
        .migrate()
}
