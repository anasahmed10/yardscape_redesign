package com.naslabs.yardscape

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class DatabaseRuntimeTest {
    private val validConfig = mapOf(
        "YARDSCAPE_DB_URL" to "jdbc:postgresql://localhost/example",
        "YARDSCAPE_DB_USER" to "local-user",
        "YARDSCAPE_DB_PASSWORD" to "local-password",
    )

    @Test
    fun seededModeDoesNotRequireDatabaseConfiguration() {
        validateStorageMode(emptyMap())
        validateStorageMode(mapOf("YARDSCAPE_STORAGE_MODE" to "seeded"))
    }

    @Test
    fun developmentAuthRequiresExplicitOptInAndValidLocalKey() {
        assertEquals(null, developmentAuthConfig(emptyMap()))
        assertFailsWith<IllegalStateException> { developmentAuthConfig(mapOf("YARDSCAPE_DEV_AUTH" to "enabled")) }
        assertFailsWith<IllegalStateException> {
            developmentAuthConfig(validConfig + mapOf("YARDSCAPE_DEV_AUTH" to "enabled", "YARDSCAPE_DEV_AUTH_KEY" to "short"))
        }
        assertFailsWith<IllegalStateException> { developmentAuthConfig(mapOf("YARDSCAPE_DEV_AUTH" to "typo")) }
        val config = developmentAuthConfig(validConfig + mapOf("YARDSCAPE_DEV_AUTH" to "enabled", "YARDSCAPE_DEV_AUTH_KEY" to "a".repeat(32)))
        assertEquals("local-user", config?.database?.user)
    }

    @Test
    fun migrationRequiresEachDatabaseSettingAndRejectsNonPostgresUrls() {
        for (name in validConfig.keys) {
            val error = assertFailsWith<IllegalArgumentException> { DatabaseConfig.fromEnvironment(validConfig - name) }
            assertContains(error.message.orEmpty(), name)
            assertFailsWith<IllegalArgumentException> { DatabaseConfig.fromEnvironment(validConfig + (name to " ")) }
        }
        assertFailsWith<IllegalArgumentException> {
            DatabaseConfig.fromEnvironment(validConfig + ("YARDSCAPE_DB_URL" to "jdbc:h2:mem:test"))
        }
        assertFailsWith<IllegalArgumentException> {
            DatabaseConfig.fromEnvironment(validConfig + ("YARDSCAPE_DB_URL" to "jdbc:postgresql://localhost/example?password=secret"))
        }
        assertEquals("local-user", DatabaseConfig.fromEnvironment(validConfig).user)
    }

    @Test
    fun persistentModeDoesNotSilentlyServeSeededData() {
        val missing = assertFailsWith<IllegalArgumentException> {
            validateStorageMode(mapOf("YARDSCAPE_STORAGE_MODE" to "persistent"))
        }
        assertContains(missing.message.orEmpty(), "YARDSCAPE_DB_URL")
        validateStorageMode(validConfig + ("YARDSCAPE_STORAGE_MODE" to "persistent"))
        assertFailsWith<IllegalStateException> { persistentStorageConfig(validConfig + ("YARDSCAPE_STORAGE_MODE" to "persistent"), false) }
        assertEquals("local-user", persistentStorageConfig(validConfig + ("YARDSCAPE_STORAGE_MODE" to "persistent"), true)?.user)
        assertFailsWith<IllegalStateException> { validateStorageMode(mapOf("YARDSCAPE_STORAGE_MODE" to "typo")) }
    }
}
