package com.naslabs.yardscape

import io.ktor.client.request.*
import io.ktor.client.request.forms.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import org.junit.Assume.assumeTrue
import java.sql.DriverManager
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import kotlin.test.*

class DevelopmentAuthIntegrationTest {
    private class MutableClock(var instant: Instant) : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = instant
    }

    @Test
    fun challengeAndSessionLifecycleUsesPersistentSingleUseSecrets() {
        assumeTrue("Requires the isolated PostGIS CI database", System.getenv("YARDSCAPE_AUTH_TEST") == "1")
        val config = DatabaseConfig.fromEnvironment(System.getenv())
        require(config.url.substringAfterLast('/') == "yardscape_test")
        val clock = MutableClock(Instant.parse("2030-01-01T00:00:00Z"))
        val mailbox = DevelopmentMailbox()
        val auth = DevelopmentAuthService(config, clock, mailbox)
        val key = "example-local-development-key-for-tests"
        val email = "${UUID.randomUUID()}@example.invalid"

        testApplication {
            application { module(auth, key) }
            assertEquals(HttpStatusCode.BadRequest,
                client.submitForm("/auth/challenges", parameters { append("email", "someone@example.com") }).status)
            suspend fun issue(): String {
                val response = client.submitForm("/auth/challenges", parameters { append("email", email) })
                assertEquals(HttpStatusCode.Accepted, response.status)
                return jsonValue(response.bodyAsText(), "challengeId")
            }
            suspend fun delivery(id: String): String {
                assertEquals(HttpStatusCode.Forbidden, client.get("/auth/dev/challenges/$id").status)
                val response = client.get("/auth/dev/challenges/$id") { header("X-Yardscape-Dev-Key", key) }
                assertEquals(HttpStatusCode.OK, response.status)
                return jsonValue(response.bodyAsText(), "code")
            }
            suspend fun consume(id: String, code: String) =
                client.submitForm("/auth/challenges/$id/consume", parameters { append("code", code) })
            suspend fun refresh(token: String) =
                client.submitForm("/auth/refresh", parameters { append("refreshToken", token) })
            suspend fun me(token: String) = client.get("/auth/me") { bearerAuth(token) }

            val id = issue()
            val code = delivery(id)
            assertEquals(HttpStatusCode.Unauthorized, consume(id, "wrong").status)
            val response = consume(id, code)
            assertEquals(HttpStatusCode.OK, response.status)
            val access = jsonValue(response.bodyAsText(), "accessToken")
            val refresh = jsonValue(response.bodyAsText(), "refreshToken")
            assertEquals(HttpStatusCode.Unauthorized, consume(id, code).status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me").status)
            assertEquals(HttpStatusCode.OK, me(access).status)

            DriverManager.getConnection(config.url, config.user, config.password).use { connection ->
                connection.prepareStatement("SELECT code_hash FROM auth_challenges WHERE id = ?").use { statement ->
                    statement.setObject(1, UUID.fromString(id))
                    statement.executeQuery().use { result -> assertTrue(result.next()); assertNotEquals(code, result.getString(1)) }
                }
                connection.prepareStatement("SELECT refresh_token_hash, access_token_hash FROM sessions WHERE user_id = (SELECT id FROM users WHERE email = ?)").use { statement ->
                    statement.setString(1, email)
                    statement.executeQuery().use { result ->
                        assertTrue(result.next()); assertNotEquals(refresh, result.getString(1)); assertNotEquals(access, result.getString(2))
                    }
                }
            }

            val rotated = refresh(refresh)
            assertEquals(HttpStatusCode.OK, rotated.status)
            val nextAccess = jsonValue(rotated.bodyAsText(), "accessToken")
            val nextRefresh = jsonValue(rotated.bodyAsText(), "refreshToken")
            assertNotEquals(access, nextAccess)
            assertNotEquals(refresh, nextRefresh)
            assertEquals(HttpStatusCode.Unauthorized, refresh(refresh).status)
            assertEquals(HttpStatusCode.Unauthorized, me(access).status)
            assertEquals(HttpStatusCode.OK, me(nextAccess).status)
            val logout = client.post("/auth/logout") { bearerAuth(nextAccess) }
            assertEquals(HttpStatusCode.NoContent, logout.status)
            assertEquals(HttpStatusCode.Unauthorized, me(nextAccess).status)
            assertEquals(HttpStatusCode.Unauthorized, refresh(nextRefresh).status)

            val expiringId = issue()
            val expiringCode = delivery(expiringId)
            clock.instant = clock.instant.plusSeconds(600)
            assertEquals(HttpStatusCode.Unauthorized, consume(expiringId, expiringCode).status)
            assertEquals(HttpStatusCode.NotFound, client.get("/auth/dev/challenges/$expiringId") { header("X-Yardscape-Dev-Key", key) }.status)
            val freshId = issue()
            val freshResponse = consume(freshId, delivery(freshId))
            assertEquals(HttpStatusCode.OK, freshResponse.status)
            val expiringAccess = jsonValue(freshResponse.bodyAsText(), "accessToken")
            val longLivedRefresh = jsonValue(freshResponse.bodyAsText(), "refreshToken")
            clock.instant = clock.instant.plusSeconds(900)
            assertEquals(HttpStatusCode.Unauthorized, me(expiringAccess).status)
            val active = refresh(longLivedRefresh)
            assertEquals(HttpStatusCode.OK, active.status)
            val disabledAccess = jsonValue(active.bodyAsText(), "accessToken")
            val disabledRefresh = jsonValue(active.bodyAsText(), "refreshToken")
            DriverManager.getConnection(config.url, config.user, config.password).use { connection ->
                connection.prepareStatement("UPDATE users SET disabled_at = now() WHERE email = ?").use { sql ->
                    sql.setString(1, email); assertEquals(1, sql.executeUpdate())
                }
            }
            assertEquals(HttpStatusCode.Unauthorized, me(disabledAccess).status)
            assertEquals(HttpStatusCode.Unauthorized, refresh(disabledRefresh).status)
            val separateId = checkNotNull(auth.issueChallenge("${UUID.randomUUID()}@example.invalid"))
            val separate = checkNotNull(auth.consume(separateId, checkNotNull(auth.delivery(separateId))))
            clock.instant = clock.instant.plusSeconds(7L * 24 * 60 * 60)
            assertEquals(HttpStatusCode.Unauthorized, refresh(separate.refreshToken).status)
        }
    }

    @Test
    fun simultaneousRedemptionAndRotationEachHaveOnlyOneWinner() {
        assumeTrue("Requires the isolated PostGIS CI database", System.getenv("YARDSCAPE_AUTH_TEST") == "1")
        val config = DatabaseConfig.fromEnvironment(System.getenv())
        require(config.url.substringAfterLast('/') == "yardscape_test")
        val auth = DevelopmentAuthService(config)
        val id = checkNotNull(auth.issueChallenge("${UUID.randomUUID()}@example.invalid"))
        val code = checkNotNull(auth.delivery(id))
        val executor = Executors.newFixedThreadPool(2)
        try {
            fun <T> race(operation: () -> T): List<T> {
                val start = CountDownLatch(1)
                val futures = (1..2).map { executor.submit<T> { start.await(); operation() } }
                start.countDown()
                return futures.map { it.get() }
            }
            val sessions = race { auth.consume(id, code) }.filterNotNull()
            assertEquals(1, sessions.size)
            val rotations = race { auth.refresh(sessions.single().refreshToken) }.filterNotNull()
            assertEquals(1, rotations.size)
        } finally {
            executor.shutdownNow()
        }
    }

    private fun jsonValue(json: String, field: String): String =
        Regex("\"$field\":\"([^\"]+)\"").find(json)?.groupValues?.get(1) ?: error("missing $field")
}
