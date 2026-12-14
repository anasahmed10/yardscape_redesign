package com.naslabs.yardscape.api

import com.naslabs.yardscape.DatabaseConfig
import com.naslabs.yardscape.DevelopmentAuthService
import com.naslabs.yardscape.domain.EventStatus
import com.naslabs.yardscape.domain.ExactAddress
import com.naslabs.yardscape.domain.LocationRevealPolicy
import com.naslabs.yardscape.domain.LocationRevealDecision
import com.naslabs.yardscape.domain.LocationVisibility
import com.naslabs.yardscape.domain.Rsvp
import com.naslabs.yardscape.domain.RsvpStatus
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.util.UUID

/** Local-development PostgreSQL repository. Public methods never select private location fields. */
internal class PersistentEventRepository(private val config: DatabaseConfig, private val clock: Clock = Clock.systemUTC()) {
    private fun connection(): Connection = DriverManager.getConnection(config.url, config.user, config.password)
    private fun now(): Instant = clock.instant()

    fun publicPreviews(viewer: UUID? = null): List<PublicEventPreviewDto> = connection().use { db ->
        db.prepareStatement("$PUBLIC_SELECT WHERE e.ends_at > ? ${if (viewer != null) BLOCK_FILTER else ""} ORDER BY e.starts_at, e.id").use { sql ->
            sql.setTimestamp(1, Timestamp.from(now()))
            if (viewer != null) { sql.setObject(2, viewer); sql.setObject(3, viewer) }
            sql.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.preview()) } }
        }
    }

    fun publicDetail(id: UUID, viewer: UUID? = null): PublicEventDetailDto? = connection().use { db ->
        db.prepareStatement("$PUBLIC_SELECT WHERE e.id = ? AND e.ends_at > ? ${if (viewer != null) BLOCK_FILTER else ""}").use { sql ->
            sql.setObject(1, id); sql.setTimestamp(2, Timestamp.from(now()))
            if (viewer != null) { sql.setObject(3, viewer); sql.setObject(4, viewer) }
            sql.executeQuery().use { rows -> if (rows.next()) rows.detail() else null }
        }
    }

    fun hostEvents(host: UUID): List<PublicEventPreviewDto> = connection().use { db ->
        db.prepareStatement("$HOST_SELECT WHERE e.host_user_id = ? ORDER BY e.starts_at, e.id").use { sql ->
            sql.setObject(1, host)
            sql.executeQuery().use { rows -> buildList { while (rows.next()) add(rows.preview()) } }
        }
    }

    fun createDraft(host: UUID, title: String): PublicEventDetailDto = transaction { db ->
        val id = UUID.randomUUID()
        val start = now().plusSeconds(24 * 60 * 60)
        db.prepareStatement("INSERT INTO yard_sale_events (id,host_user_id,title,starts_at,ends_at) VALUES (?,?,?,?,?)").use { sql ->
            sql.setObject(1, id); sql.setObject(2, host); sql.setString(3, title)
            sql.setTimestamp(4, Timestamp.from(start)); sql.setTimestamp(5, Timestamp.from(start.plusSeconds(4 * 60 * 60)))
            sql.executeUpdate()
        }
        db.prepareStatement("INSERT INTO event_public_locations (event_id,neighborhood,city,area_description) VALUES (?,'Area not set','City not set','Approximate area not set')").use { sql ->
            sql.setObject(1, id); sql.executeUpdate()
        }
        checkNotNull(hostDetail(db, id, host))
    }

    fun update(host: UUID, id: UUID, title: String?, description: String?): PublicEventDetailDto? = transaction { db ->
        val changed = db.prepareStatement("""
            UPDATE yard_sale_events SET title = COALESCE(?,title), description = COALESCE(?,description), updated_at = ?
            WHERE id = ? AND host_user_id = ? AND status IN ('DRAFT','PUBLISHED','HIDDEN')
        """.trimIndent()).use { sql ->
            sql.setString(1, title); sql.setString(2, description); sql.setTimestamp(3, Timestamp.from(now()))
            sql.setObject(4, id); sql.setObject(5, host); sql.executeUpdate()
        }
        if (changed == 1) hostDetail(db, id, host) else null
    }

    fun cancel(host: UUID, id: UUID): Boolean = transaction { db ->
        val timestamp = Timestamp.from(now())
        val changed = db.prepareStatement("""
            UPDATE yard_sale_events SET status = 'CANCELLED', cancelled_at = COALESCE(cancelled_at, ?), updated_at = ?
            WHERE id = ? AND host_user_id = ? AND status <> 'COMPLETED'
        """.trimIndent()).use { sql ->
            sql.setTimestamp(1, timestamp); sql.setTimestamp(2, timestamp); sql.setObject(3, id); sql.setObject(4, host); sql.executeUpdate()
        }
        if (changed == 0) return@transaction false
        db.prepareStatement("UPDATE rsvps SET location_visibility = 'REVOKED', revoked_at = COALESCE(revoked_at, ?) WHERE event_id = ?").use { sql ->
            sql.setTimestamp(1, timestamp); sql.setObject(2, id); sql.executeUpdate()
        }
        true
    }

    /** Auto-accept is development-only. An existing denied/revoked grant is never reopened here. */
    fun submitRsvp(eventId: UUID, shopper: UUID): Rsvp? = transaction { db ->
        val state = eventState(db, eventId, "UPDATE") ?: return@transaction null
        if (state.status != EventStatus.PUBLISHED || now().toEpochMilli() >= state.endsAt || blocked(db, state.host, shopper)) return@transaction null
        db.prepareStatement("""
            INSERT INTO rsvps(id,event_id,shopper_user_id,status,location_visibility,requested_at,accepted_at)
            VALUES (?,?,?,'ACCEPTED','RSVP_ACCEPTED',?,?) ON CONFLICT (event_id,shopper_user_id) DO NOTHING
        """.trimIndent()).use { sql ->
            val timestamp = Timestamp.from(now())
            sql.setObject(1, UUID.randomUUID()); sql.setObject(2, eventId); sql.setObject(3, shopper)
            sql.setTimestamp(4, timestamp); sql.setTimestamp(5, timestamp); sql.executeUpdate()
        }
        rsvp(db, eventId, shopper, false)
    }

    fun cancelRsvp(eventId: UUID, shopper: UUID): Boolean = connection().use { db ->
        db.prepareStatement("""
            UPDATE rsvps SET status = 'CANCELLED', location_visibility = 'REVOKED',
                cancelled_at = COALESCE(cancelled_at, ?), revoked_at = COALESCE(revoked_at, ?)
            WHERE event_id = ? AND shopper_user_id = ?
        """.trimIndent()).use { sql ->
            val timestamp = Timestamp.from(now())
            sql.setTimestamp(1, timestamp); sql.setTimestamp(2, timestamp); sql.setObject(3, eventId); sql.setObject(4, shopper)
            sql.executeUpdate() == 1
        }
    }

    /** Audit and protected read commit atomically; an audit failure never returns an address. */
    fun exactLocation(eventId: UUID?, auth: DevelopmentAuthService, token: String?): RevealResult = transaction { db ->
        val shopper = token?.let { auth.authenticatedUser(db, it, true) }
        if (shopper == null) {
            audit(db, eventId, null, "LOCATION_REVEAL_DENIED_NOT_AUTHENTICATED")
            return@transaction RevealResult.Unauthenticated
        }
        if (eventId == null) {
            audit(db, null, shopper, "LOCATION_REVEAL_DENIED_NOT_FOUND")
            return@transaction RevealResult.NotFound
        }
        val state = eventState(db, eventId, "SHARE")
        if (state == null) {
            audit(db, null, shopper, "LOCATION_REVEAL_DENIED_NOT_FOUND")
            return@transaction RevealResult.NotFound
        }
        val rsvp = rsvp(db, eventId, shopper, true)
        val decision = LocationRevealPolicy.decision(
                eventId.toString(), state.status, state.endsAt, rsvp, now().toEpochMilli(), blocked(db, state.host, shopper),
            )
        if (decision != LocationRevealDecision.ALLOWED) {
            val reason = when (decision) {
                LocationRevealDecision.INACTIVE_EVENT -> "EVENT_INACTIVE"
                LocationRevealDecision.EXPIRED -> "EXPIRED"
                LocationRevealDecision.NOT_ACCEPTED -> "NOT_ACCEPTED"
                LocationRevealDecision.REVOKED -> "REVOKED"
                LocationRevealDecision.BLOCKED -> "BLOCKED"
                LocationRevealDecision.ALLOWED -> error("unreachable")
            }
            audit(db, eventId, shopper, "LOCATION_REVEAL_DENIED_$reason")
            return@transaction RevealResult.Unavailable
        }
        // This is the only repository query that selects protected location columns.
        val location = db.prepareStatement("""
            SELECT street_address,unit,city,region,postal_code,access_instructions,
                   ST_Y(precise_geography::geometry) AS latitude, ST_X(precise_geography::geometry) AS longitude
            FROM event_private_locations WHERE event_id = ?
        """.trimIndent()).use { sql ->
            sql.setObject(1, eventId)
            sql.executeQuery().use { rows ->
                if (!rows.next()) null else {
                    val latitude = (rows.getObject("latitude") as? Number)?.toDouble()
                    val longitude = (rows.getObject("longitude") as? Number)?.toDouble()
                    if (latitude == null || longitude == null) null else ExactAddress(
                        rows.getString("street_address"), rows.getString("unit"), rows.getString("city"),
                        rows.getString("region"), rows.getString("postal_code"), latitude, longitude, rows.getString("access_instructions"),
                    )
                }
            }
        }
        if (location == null) {
            audit(db, eventId, shopper, "LOCATION_REVEAL_DENIED_LOCATION_UNAVAILABLE")
            RevealResult.Unavailable
        } else {
            audit(db, eventId, shopper, "LOCATION_REVEAL_ALLOWED")
            RevealResult.Allowed(location)
        }
    }

    private fun audit(db: Connection, eventId: UUID?, actor: UUID?, action: String) {
        db.prepareStatement("""
            INSERT INTO sensitive_audit_logs (id, actor_user_id, event_id, action_type, request_id)
            VALUES (?, ?, (SELECT id FROM yard_sale_events WHERE id = ?), ?, ?)
        """.trimIndent()).use { sql ->
            sql.setObject(1, UUID.randomUUID()); sql.setObject(2, actor); sql.setObject(3, eventId)
            sql.setString(4, action); sql.setString(5, UUID.randomUUID().toString()); sql.executeUpdate()
        }
    }

    private data class EventState(val host: UUID, val status: EventStatus, val endsAt: Long)

    private fun eventState(db: Connection, id: UUID, lock: String): EventState? =
        db.prepareStatement("SELECT host_user_id,status,ends_at FROM yard_sale_events WHERE id = ? FOR $lock").use { sql ->
            sql.setObject(1, id)
            sql.executeQuery().use { rows -> if (rows.next()) EventState(rows.getObject(1, UUID::class.java), EventStatus.valueOf(rows.getString(2)), rows.getTimestamp(3).time) else null }
        }

    private fun blocked(db: Connection, host: UUID, shopper: UUID): Boolean =
        db.prepareStatement("SELECT 1 FROM blocks WHERE (blocker_user_id = ? AND blocked_user_id = ?) OR (blocker_user_id = ? AND blocked_user_id = ?) LIMIT 1").use { sql ->
            sql.setObject(1, host); sql.setObject(2, shopper); sql.setObject(3, shopper); sql.setObject(4, host)
            sql.executeQuery().use { it.next() }
        }

    private fun rsvp(db: Connection, event: UUID, shopper: UUID, lock: Boolean): Rsvp? =
        db.prepareStatement("SELECT id,status,location_visibility FROM rsvps WHERE event_id = ? AND shopper_user_id = ?${if (lock) " FOR SHARE" else ""}").use { sql ->
            sql.setObject(1, event); sql.setObject(2, shopper)
            sql.executeQuery().use { rows -> if (rows.next()) Rsvp(rows.getObject(1).toString(), event.toString(), shopper.toString(), RsvpStatus.valueOf(rows.getString(2)), LocationVisibility.valueOf(rows.getString(3))) else null }
        }

    private fun hostDetail(db: Connection, id: UUID, host: UUID): PublicEventDetailDto? =
        db.prepareStatement("$HOST_SELECT WHERE e.id = ? AND e.host_user_id = ?").use { sql ->
            sql.setObject(1, id); sql.setObject(2, host)
            sql.executeQuery().use { rows -> if (rows.next()) rows.detail() else null }
        }

    private fun ResultSet.strings(column: String): List<String> =
        (getArray(column).array as Array<*>).map { it as String }

    private fun ResultSet.preview() = PublicEventPreviewDto(getObject("id").toString(), getString("title"),
        getTimestamp("starts_at").time, getTimestamp("ends_at").time, strings("categories"), getString("neighborhood"),
        getString("city"), getString("area_description"), getString("distance_label"), getString("status"))

    private fun ResultSet.detail() = PublicEventDetailDto(getObject("id").toString(), getString("title"), getString("description"),
        getTimestamp("starts_at").time, getTimestamp("ends_at").time, strings("categories"), strings("payments"),
        strings("accessibility"), getString("neighborhood"), getString("city"), getString("area_description"),
        getString("distance_label"), getString("status"))

    private fun <T> transaction(block: (Connection) -> T): T = connection().use { db ->
        db.autoCommit = false
        try { block(db).also { db.commit() } } catch (failure: Throwable) { db.rollback(); throw failure }
    }

    companion object {
        private const val BLOCK_FILTER = """AND NOT EXISTS (
            SELECT 1 FROM yard_sale_events owner_event JOIN blocks b ON
              (b.blocker_user_id = ? AND b.blocked_user_id = owner_event.host_user_id) OR
              (b.blocked_user_id = ? AND b.blocker_user_id = owner_event.host_user_id)
            WHERE owner_event.id = e.id)"""
        private const val PUBLIC_FIELDS = """e.id,e.title,e.description,e.starts_at,e.ends_at,e.status,
            e.neighborhood,e.city,e.area_description,e.distance_label,
            ARRAY(SELECT category_key FROM event_categories c WHERE c.event_id=e.id ORDER BY category_key) AS categories,
            ARRAY(SELECT payment_type FROM event_payment_types p WHERE p.event_id=e.id ORDER BY payment_type) AS payments,
            ARRAY(SELECT note FROM event_accessibility_notes a WHERE a.event_id=e.id ORDER BY note) AS accessibility"""
        private const val PUBLIC_SELECT = "SELECT $PUBLIC_FIELDS FROM public_event_previews e"
        private const val HOST_SELECT = """SELECT e.id,e.title,e.description,e.starts_at,e.ends_at,e.status,
            l.neighborhood,l.city,l.area_description,l.distance_label,
            ARRAY(SELECT category_key FROM event_categories c WHERE c.event_id=e.id ORDER BY category_key) AS categories,
            ARRAY(SELECT payment_type FROM event_payment_types p WHERE p.event_id=e.id ORDER BY payment_type) AS payments,
            ARRAY(SELECT note FROM event_accessibility_notes a WHERE a.event_id=e.id ORDER BY note) AS accessibility
            FROM yard_sale_events e JOIN event_public_locations l ON l.event_id=e.id"""
    }
}

internal sealed interface RevealResult {
    class Allowed(val location: ExactAddress) : RevealResult
    data object Unauthenticated : RevealResult
    data object NotFound : RevealResult
    data object Unavailable : RevealResult
}
