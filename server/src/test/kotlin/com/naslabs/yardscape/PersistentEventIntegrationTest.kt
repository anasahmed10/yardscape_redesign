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

class PersistentEventIntegrationTest {
    @Test
    fun persistedPublicAndAuthorizedFlowsRespectLocationAndOwnership() {
        assumeTrue("Requires the isolated PostGIS database", System.getenv("YARDSCAPE_AUTH_TEST") == "1")
        val config = DatabaseConfig.fromEnvironment(System.getenv())
        require(config.url.substringAfterLast('/') == "yardscape_test")
        val auth = DevelopmentAuthService(config)
        fun login(): Pair<String, UUID> {
            val id = checkNotNull(auth.issueChallenge("${UUID.randomUUID()}@example.invalid"))
            val token = checkNotNull(auth.consume(id, checkNotNull(auth.delivery(id)))).accessToken
            return token to checkNotNull(auth.authenticatedUser(token))
        }
        val (hostToken, hostId) = login()
        val (shopperToken, shopperId) = login()
        val (otherToken, otherId) = login()
        val (revokedToken, _) = login()
        val eventId = UUID.randomUUID()
        val now = Instant.now()
        DriverManager.getConnection(config.url, config.user, config.password).use { db ->
            db.prepareStatement("INSERT INTO yard_sale_events (id,host_user_id,title,description,starts_at,ends_at,status) VALUES (?,?,'Public sale','Public description',?,?,'PUBLISHED')").use { sql ->
                sql.setObject(1, eventId); sql.setObject(2, hostId)
                sql.setTimestamp(3, Timestamp.from(now.minusSeconds(60))); sql.setTimestamp(4, Timestamp.from(now.plusSeconds(3600))); sql.executeUpdate()
            }
            db.prepareStatement("INSERT INTO event_public_locations (event_id,neighborhood,city,area_description) VALUES (?,'Broad neighborhood','Public city','Near a park')").use { sql ->
                sql.setObject(1, eventId); sql.executeUpdate()
            }
            db.prepareStatement("INSERT INTO event_private_locations (event_id,street_address,city,region,postal_code,precise_geography,access_instructions) VALUES (?,'Sensitive street','Private city','XX','00000',ST_SetSRID(ST_MakePoint(-122.0,47.0),4326)::geography,'Sensitive instructions')").use { sql ->
                sql.setObject(1, eventId); sql.executeUpdate()
            }
            db.prepareStatement("INSERT INTO event_categories(event_id,category_key) VALUES (?,'books')").use { sql -> sql.setObject(1, eventId); sql.executeUpdate() }
        }
        testApplication {
            application { module(auth, "test-development-key-with-enough-characters", PersistentEventRepository(config)) }
            fun io.ktor.client.request.HttpRequestBuilder.asUser(token: String) { bearerAuth(token) }
            val list = client.get("/events").bodyAsText()
            val detail = client.get("/events/$eventId").bodyAsText()
            for (body in listOf(list, detail)) {
                assertContains(body, "Public sale"); assertContains(body, "Broad neighborhood")
                assertFalse(body.contains("Sensitive street")); assertFalse(body.contains("Sensitive instructions"))
                assertFalse(body.contains("latitude")); assertFalse(body.contains("longitude"))
            }
            assertEquals(HttpStatusCode.Unauthorized, client.get("/events/$eventId/location").status)
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(shopperToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.post("/events/$eventId/rsvps?shopperId=$shopperId").status)
            val rsvp = client.post("/events/$eventId/rsvps?shopperId=$otherId") { asUser(shopperToken) }
            assertEquals(HttpStatusCode.OK, rsvp.status)
            assertContains(rsvp.bodyAsText(), shopperId.toString())
            assertFalse(rsvp.bodyAsText().contains(otherId.toString()))
            val reveal = client.get("/events/$eventId/location") { asUser(shopperToken) }
            assertEquals(HttpStatusCode.OK, reveal.status)
            assertContains(reveal.bodyAsText(), "Sensitive street")
            assertEquals("no-store", reveal.headers[HttpHeaders.CacheControl])
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(otherToken) }.status)
            assertEquals(HttpStatusCode.OK, client.post("/events/$eventId/rsvps") { asUser(revokedToken) }.status)
            assertTrue(auth.logout(revokedToken))
            assertEquals(HttpStatusCode.Unauthorized, client.get("/events/$eventId/location") { asUser(revokedToken) }.status)

            DriverManager.getConnection(config.url, config.user, config.password).use { db ->
                db.prepareStatement("UPDATE yard_sale_events SET ends_at=? WHERE id=?").use { sql ->
                    sql.setTimestamp(1, Timestamp.from(now.minusSeconds(30))); sql.setObject(2, eventId); sql.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location?now=0") { asUser(shopperToken) }.status)
            assertEquals(HttpStatusCode.NotFound, client.get("/events/$eventId").status)
            DriverManager.getConnection(config.url, config.user, config.password).use { db ->
                db.prepareStatement("UPDATE yard_sale_events SET ends_at=? WHERE id=?").use { sql ->
                    sql.setTimestamp(1, Timestamp.from(now.plusSeconds(3600))); sql.setObject(2, eventId); sql.executeUpdate()
                }
            }

            DriverManager.getConnection(config.url, config.user, config.password).use { db ->
                db.prepareStatement("INSERT INTO blocks(blocker_user_id,blocked_user_id) VALUES (?,?)").use { sql ->
                    sql.setObject(1, hostId); sql.setObject(2, shopperId); sql.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(shopperToken) }.status)
            assertFalse(client.get("/events") { asUser(shopperToken) }.bodyAsText().contains(eventId.toString()))
            assertEquals(HttpStatusCode.NotFound, client.get("/events/$eventId") { asUser(shopperToken) }.status)
            assertEquals(HttpStatusCode.OK, client.get("/events/$eventId").status)
            DriverManager.getConnection(config.url, config.user, config.password).use { db ->
                db.prepareStatement("DELETE FROM blocks WHERE blocker_user_id = ? AND blocked_user_id = ?").use { sql ->
                    sql.setObject(1, hostId); sql.setObject(2, shopperId); sql.executeUpdate()
                }
                db.prepareStatement("INSERT INTO blocks(blocker_user_id,blocked_user_id) VALUES (?,?)").use { sql ->
                    sql.setObject(1, shopperId); sql.setObject(2, hostId); sql.executeUpdate()
                }
            }
            assertEquals(HttpStatusCode.NotFound, client.get("/events/$eventId") { asUser(shopperToken) }.status)
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(shopperToken) }.status)
            DriverManager.getConnection(config.url, config.user, config.password).use { db ->
                db.prepareStatement("DELETE FROM blocks WHERE blocker_user_id = ? AND blocked_user_id = ?").use { sql ->
                    sql.setObject(1, shopperId); sql.setObject(2, hostId); sql.executeUpdate()
                }
                db.prepareStatement("UPDATE rsvps SET location_visibility='REVOKED' WHERE event_id=? AND shopper_user_id=?").use { sql ->
                    sql.setObject(1, eventId); sql.setObject(2, shopperId); sql.executeUpdate()
                }
            }
            assertContains(client.post("/events/$eventId/rsvps") { asUser(shopperToken) }.bodyAsText(), "REVOKED")
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(shopperToken) }.status)
            assertEquals(HttpStatusCode.OK, client.post("/events/$eventId/rsvps") { asUser(otherToken) }.status)
            assertEquals(HttpStatusCode.OK, client.delete("/events/$eventId/rsvps/me") { asUser(otherToken) }.status)
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(otherToken) }.status)

            assertEquals(HttpStatusCode.NotFound, client.patch("/events/$eventId?title=Hijacked&hostId=$hostId") { asUser(otherToken) }.status)
            assertEquals(HttpStatusCode.OK, client.patch("/events/$eventId?title=Updated") { asUser(hostToken) }.status)
            assertContains(client.get("/events/$eventId").bodyAsText(), "Updated")
            assertEquals("Updated", PersistentEventRepository(config).publicDetail(eventId)?.title)
            assertEquals(HttpStatusCode.NotFound, client.post("/events/$eventId/cancel") { asUser(otherToken) }.status)
            assertEquals(HttpStatusCode.OK, client.post("/events/$eventId/cancel") { asUser(hostToken) }.status)
            assertEquals(HttpStatusCode.Forbidden, client.get("/events/$eventId/location") { asUser(shopperToken) }.status)
            assertEquals(HttpStatusCode.NotFound, client.get("/events/$eventId").status)

            val draft = client.post("/events?title=Host+draft") { asUser(hostToken) }
            assertEquals(HttpStatusCode.Created, draft.status)
            val draftId = Regex("\"id\":\"([^\"]+)\"").find(draft.bodyAsText())!!.groupValues[1]
            assertContains(client.get("/host/events") { asUser(hostToken) }.bodyAsText(), draftId)
            assertFalse(client.get("/host/events") { asUser(otherToken) }.bodyAsText().contains(draftId))
            assertEquals(HttpStatusCode.NotFound, client.get("/events/$draftId").status)
        }
        DriverManager.getConnection(config.url, config.user, config.password).use { db ->
            db.prepareStatement("SELECT status,location_visibility FROM rsvps WHERE event_id = ? AND shopper_user_id = ?").use { sql ->
                sql.setObject(1, eventId); sql.setObject(2, shopperId)
                sql.executeQuery().use { row -> assertTrue(row.next()); assertEquals("ACCEPTED", row.getString(1)); assertEquals("REVOKED", row.getString(2)) }
            }
        }
    }
}
