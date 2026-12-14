package com.naslabs.yardscape

import com.naslabs.yardscape.api.PersistentEventRepository
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.server.testing.*
import org.junit.Assume.assumeTrue
import java.sql.DriverManager
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID
import kotlin.test.*

class RevealAuditIntegrationTest {
    @Test
    fun auditWriteFailureDoesNotReturnProtectedLocation() {
        assumeTrue("Requires the isolated PostGIS database", System.getenv("YARDSCAPE_AUTH_TEST") == "1")
        val config = DatabaseConfig.fromEnvironment(System.getenv())
        require(config.url.substringAfterLast('/') == "yardscape_test")
        val auth = DevelopmentAuthService(config)
        fun login(): Pair<String, UUID> {
            val challenge = checkNotNull(auth.issueChallenge("${UUID.randomUUID()}@example.invalid"))
            val token = checkNotNull(auth.consume(challenge, checkNotNull(auth.delivery(challenge)))).accessToken
            return token to checkNotNull(auth.authenticatedUser(token))
        }
        val (_, host) = login()
        val (token, shopper) = login()
        val event = UUID.randomUUID()
        val now = Instant.now()
        val suffix = UUID.randomUUID().toString().replace("-", "")
        val functionName = "audit_fail_$suffix"
        val triggerName = "audit_trigger_$suffix"
        DriverManager.getConnection(config.url, config.user, config.password).use { db ->
            db.prepareStatement("INSERT INTO yard_sale_events(id,host_user_id,title,starts_at,ends_at,status) VALUES (?,?,'Audit failure',?,?,'PUBLISHED')").use { sql ->
                sql.setObject(1, event); sql.setObject(2, host); sql.setTimestamp(3, Timestamp.from(now.minusSeconds(60)))
                sql.setTimestamp(4, Timestamp.from(now.plusSeconds(3600))); sql.executeUpdate()
            }
            db.prepareStatement("INSERT INTO event_private_locations(event_id,street_address,city,region,postal_code,precise_geography) VALUES (?,'Do not leak this street','City','XX','00000',ST_SetSRID(ST_MakePoint(-122.0,47.0),4326)::geography)").use { sql -> sql.setObject(1, event); sql.executeUpdate() }
            db.prepareStatement("INSERT INTO rsvps(id,event_id,shopper_user_id,status,location_visibility) VALUES (?,?,?,'ACCEPTED','RSVP_ACCEPTED')").use { sql ->
                sql.setObject(1, UUID.randomUUID()); sql.setObject(2, event); sql.setObject(3, shopper); sql.executeUpdate()
            }
            db.createStatement().use { sql ->
                sql.execute("CREATE FUNCTION $functionName() RETURNS trigger LANGUAGE plpgsql AS 'BEGIN RAISE EXCEPTION ''audit unavailable''; END'")
                sql.execute("CREATE TRIGGER $triggerName BEFORE INSERT ON sensitive_audit_logs FOR EACH ROW EXECUTE FUNCTION $functionName()")
            }
        }
        try {
            testApplication {
                application { module(auth, "test-development-key-with-enough-characters", PersistentEventRepository(config)) }
                val attempt = runCatching { client.get("/events/$event/location") { bearerAuth(token) } }
                if (attempt.isSuccess) {
                    val response = attempt.getOrThrow()
                    assertTrue(response.status.value >= 500)
                    assertFalse(response.bodyAsText().contains("Do not leak this street"))
                } else {
                    assertFalse(attempt.exceptionOrNull().toString().contains("Do not leak this street"))
                }
            }
        } finally {
            DriverManager.getConnection(config.url, config.user, config.password).use { db ->
                db.createStatement().use { sql ->
                    sql.execute("DROP TRIGGER IF EXISTS $triggerName ON sensitive_audit_logs")
                    sql.execute("DROP FUNCTION IF EXISTS $functionName()")
                }
            }
        }
    }

    @Test
    fun everyRevealOutcomeIsRecordedWithoutPrivatePayloads() {
        assumeTrue("Requires the isolated PostGIS database", System.getenv("YARDSCAPE_AUTH_TEST") == "1")
        val config = DatabaseConfig.fromEnvironment(System.getenv())
        require(config.url.substringAfterLast('/') == "yardscape_test")
        val auth = DevelopmentAuthService(config)
        fun login(): Pair<String, UUID> {
            val id = checkNotNull(auth.issueChallenge("${UUID.randomUUID()}@example.invalid"))
            val token = checkNotNull(auth.consume(id, checkNotNull(auth.delivery(id)))).accessToken
            return token to checkNotNull(auth.authenticatedUser(token))
        }
        val (_, host) = login()
        val (token, shopper) = login()
        val event = UUID.randomUUID()
        val now = Instant.now()
        DriverManager.getConnection(config.url, config.user, config.password).use { db ->
            db.prepareStatement("INSERT INTO yard_sale_events (id,host_user_id,title,starts_at,ends_at,status) VALUES (?,?,'Audit fixture',?,?,'PUBLISHED')").use { sql ->
                sql.setObject(1, event); sql.setObject(2, host); sql.setTimestamp(3, Timestamp.from(now.minusSeconds(120)))
                sql.setTimestamp(4, Timestamp.from(now.plusSeconds(3600))); sql.executeUpdate()
            }
            db.prepareStatement("INSERT INTO event_public_locations(event_id,neighborhood,city,area_description) VALUES (?,'Area','City','Nearby')").use { sql -> sql.setObject(1, event); sql.executeUpdate() }
            db.prepareStatement("INSERT INTO event_private_locations(event_id,street_address,city,region,postal_code,precise_geography,access_instructions) VALUES (?,'Sensitive test street','City','XX','00000',ST_SetSRID(ST_MakePoint(-122.0,47.0),4326)::geography,'Sensitive instructions')").use { sql -> sql.setObject(1, event); sql.executeUpdate() }
        }
        fun update(sqlText: String, vararg values: Any) = DriverManager.getConnection(config.url, config.user, config.password).use { db ->
            db.prepareStatement(sqlText).use { sql -> values.forEachIndexed { i, value -> sql.setObject(i + 1, value) }; sql.executeUpdate() }
        }
        testApplication {
            application { module(auth, "test-development-key-with-enough-characters", PersistentEventRepository(config)) }
            suspend fun reveal(withToken: Boolean = true) = client.get("/events/$event/location?ignored=not-audit-data") { if (withToken) bearerAuth(token) }
            assertEquals(HttpStatusCode.Unauthorized, reveal(false).status)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            assertEquals(HttpStatusCode.OK, client.post("/events/$event/rsvps") { bearerAuth(token) }.status)
            assertContains(reveal().bodyAsText(), "Sensitive test street")
            update("UPDATE rsvps SET location_visibility='REVOKED' WHERE event_id=? AND shopper_user_id=?", event, shopper)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            update("UPDATE rsvps SET location_visibility='EXPIRED' WHERE event_id=? AND shopper_user_id=?", event, shopper)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            update("UPDATE rsvps SET location_visibility='RSVP_ACCEPTED' WHERE event_id=? AND shopper_user_id=?", event, shopper)
            update("UPDATE yard_sale_events SET ends_at=? WHERE id=?", Timestamp.from(now.minusSeconds(60)), event)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            update("UPDATE yard_sale_events SET ends_at=?,status='CANCELLED' WHERE id=?", Timestamp.from(now.plusSeconds(3600)), event)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            update("UPDATE yard_sale_events SET status='COMPLETED' WHERE id=?", event)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            update("UPDATE yard_sale_events SET status='PUBLISHED' WHERE id=?", event)
            update("INSERT INTO blocks(blocker_user_id,blocked_user_id) VALUES (?,?)", host, shopper)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            update("DELETE FROM blocks WHERE blocker_user_id=? AND blocked_user_id=?", host, shopper)
            update("DELETE FROM event_private_locations WHERE event_id=?", event)
            assertEquals(HttpStatusCode.Forbidden, reveal().status)
            assertEquals(HttpStatusCode.NotFound, client.get("/events/not-a-uuid/location") { bearerAuth(token) }.status)
            assertEquals(HttpStatusCode.OK, client.get("/events/$event").status)
        }
        DriverManager.getConnection(config.url, config.user, config.password).use { db ->
            db.prepareStatement("SELECT actor_user_id,action_type,request_id,metadata::text FROM sensitive_audit_logs WHERE event_id=? ORDER BY created_at,id").use { sql ->
                sql.setObject(1, event)
                sql.executeQuery().use { rows ->
                    val actions = mutableListOf<String>()
                    val ids = mutableSetOf<String>()
                    while (rows.next()) {
                        val actor = rows.getObject(1, UUID::class.java)
                        val action = rows.getString(2)
                        actions += action
                        if (action == "LOCATION_REVEAL_DENIED_NOT_AUTHENTICATED") assertNull(actor) else assertEquals(shopper, actor)
                        assertTrue(ids.add(rows.getString(3)))
                        assertEquals("{}", rows.getString(4))
                        assertFalse(rows.getString(3).contains("Sensitive"))
                    }
                    assertEquals(10, actions.size)
                    assertEquals(1, actions.count { it == "LOCATION_REVEAL_ALLOWED" })
                    assertEquals(1, actions.count { it == "LOCATION_REVEAL_DENIED_NOT_AUTHENTICATED" })
                    assertEquals(1, actions.count { it == "LOCATION_REVEAL_DENIED_NOT_ACCEPTED" })
                    assertEquals(1, actions.count { it == "LOCATION_REVEAL_DENIED_REVOKED" })
                    assertEquals(2, actions.count { it == "LOCATION_REVEAL_DENIED_EXPIRED" })
                    assertEquals(2, actions.count { it == "LOCATION_REVEAL_DENIED_EVENT_INACTIVE" })
                    assertEquals(1, actions.count { it == "LOCATION_REVEAL_DENIED_BLOCKED" })
                    assertEquals(1, actions.count { it == "LOCATION_REVEAL_DENIED_LOCATION_UNAVAILABLE" })
                }
            }
            db.prepareStatement("SELECT count(*) FROM sensitive_audit_logs WHERE event_id IS NULL AND actor_user_id=? AND action_type='LOCATION_REVEAL_DENIED_NOT_FOUND'").use { sql ->
                sql.setObject(1, shopper); sql.executeQuery().use { rows -> assertTrue(rows.next()); assertEquals(1, rows.getInt(1)) }
            }
        }
    }
}
