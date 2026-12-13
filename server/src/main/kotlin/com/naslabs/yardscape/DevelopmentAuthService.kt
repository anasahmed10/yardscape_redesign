package com.naslabs.yardscape

import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Timestamp
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.UUID

/** Volatile fake delivery. It is intentionally not an email transport. */
internal class DevelopmentMailbox {
    private data class Message(val code: String, val expiresAt: Instant)
    private val messages = LinkedHashMap<UUID, Message>()

    @Synchronized fun deliver(id: UUID, code: String, expiresAt: Instant) {
        while (messages.size >= 1000) messages.remove(messages.keys.first())
        messages[id] = Message(code, expiresAt)
    }
    @Synchronized fun read(id: UUID, now: Instant): String? {
        val message = messages[id] ?: return null
        if (!now.isBefore(message.expiresAt)) { messages.remove(id); return null }
        return message.code
    }
    @Synchronized fun remove(id: UUID) { messages.remove(id) }
}

internal class AuthTokens(val accessToken: String, val refreshToken: String)

/** Development-only opaque token sessions. All durable token values are SHA-256 hashes. */
internal class DevelopmentAuthService(
    private val config: DatabaseConfig,
    private val clock: Clock = Clock.systemUTC(),
    private val mailbox: DevelopmentMailbox = DevelopmentMailbox(),
) {
    private val random = SecureRandom()
    private fun token(): String = ByteArray(32).also(random::nextBytes).let {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it)
    }
    private fun hash(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    private fun connection(): Connection = DriverManager.getConnection(config.url, config.user, config.password)

    fun issueChallenge(email: String): UUID? {
        val normalized = email.trim().lowercase()
        // This local-only mock must not accept real email addresses or deliver real messages.
        if (normalized.length > 254 || !normalized.endsWith(".invalid") || !EMAIL.matches(normalized)) return null
        val id = UUID.randomUUID()
        val code = token()
        val now = clock.instant()
        connection().use { db ->
            db.prepareStatement("INSERT INTO auth_challenges (id, delivery_target, code_hash, created_at, expires_at) VALUES (?, ?, ?, ?, ?)").use { sql ->
                sql.setObject(1, id); sql.setString(2, normalized); sql.setString(3, hash(code))
                sql.setTimestamp(4, Timestamp.from(now)); sql.setTimestamp(5, Timestamp.from(now.plusSeconds(CHALLENGE_SECONDS)))
                sql.executeUpdate()
            }
        }
        mailbox.deliver(id, code, now.plusSeconds(CHALLENGE_SECONDS))
        return id
    }

    fun delivery(id: UUID): String? = mailbox.read(id, clock.instant())

    fun consume(id: UUID, code: String): AuthTokens? {
        if (!TOKEN.matches(code)) return null
        val now = clock.instant()
        val access = token()
        val refresh = token()
        val result = transaction { db ->
            val email = db.prepareStatement("""
                UPDATE auth_challenges SET consumed_at = ?
                WHERE id = ? AND code_hash = ? AND consumed_at IS NULL AND expires_at > ?
                RETURNING delivery_target
            """.trimIndent()).use { sql ->
                sql.setTimestamp(1, Timestamp.from(now)); sql.setObject(2, id)
                sql.setString(3, hash(code)); sql.setTimestamp(4, Timestamp.from(now))
                sql.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
            } ?: return@transaction null

            val user = db.prepareStatement("""
                INSERT INTO users (id, email) VALUES (?, ?)
                ON CONFLICT (lower(email)) WHERE email IS NOT NULL DO UPDATE SET email = EXCLUDED.email
                RETURNING id, disabled_at, deleted_at
            """.trimIndent()).use { sql ->
                sql.setObject(1, UUID.randomUUID()); sql.setString(2, email)
                sql.executeQuery().use { rows ->
                    check(rows.next())
                    if (rows.getTimestamp(2) != null || rows.getTimestamp(3) != null) null else rows.getObject(1, UUID::class.java)
                }
            } ?: return@transaction null

            db.prepareStatement("INSERT INTO user_profiles (user_id, display_name) VALUES (?, 'Shopper') ON CONFLICT (user_id) DO NOTHING").use { sql ->
                sql.setObject(1, user); sql.executeUpdate()
            }
            db.prepareStatement("""
                INSERT INTO sessions (id, user_id, refresh_token_hash, access_token_hash, created_at, expires_at, access_expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()).use { sql ->
                sql.setObject(1, UUID.randomUUID()); sql.setObject(2, user)
                sql.setString(3, hash(refresh)); sql.setString(4, hash(access)); sql.setTimestamp(5, Timestamp.from(now))
                sql.setTimestamp(6, Timestamp.from(now.plusSeconds(REFRESH_SECONDS)))
                sql.setTimestamp(7, Timestamp.from(now.plusSeconds(ACCESS_SECONDS)))
                sql.executeUpdate()
            }
            AuthTokens(access, refresh)
        }
        if (result != null) mailbox.remove(id)
        return result
    }

    fun refresh(refreshToken: String): AuthTokens? {
        if (!TOKEN.matches(refreshToken)) return null
        val now = clock.instant()
        val next = AuthTokens(token(), token())
        val changed = connection().use { db ->
            db.prepareStatement("""
                UPDATE sessions s SET refresh_token_hash = ?, access_token_hash = ?, access_expires_at = ?, last_used_at = ?
                WHERE s.refresh_token_hash = ? AND s.revoked_at IS NULL AND s.expires_at > ?
                  AND EXISTS (SELECT 1 FROM users u WHERE u.id = s.user_id AND u.disabled_at IS NULL AND u.deleted_at IS NULL)
            """.trimIndent()).use { sql ->
                sql.setString(1, hash(next.refreshToken)); sql.setString(2, hash(next.accessToken))
                sql.setTimestamp(3, Timestamp.from(now.plusSeconds(ACCESS_SECONDS))); sql.setTimestamp(4, Timestamp.from(now))
                sql.setString(5, hash(refreshToken)); sql.setTimestamp(6, Timestamp.from(now))
                sql.executeUpdate()
            }
        }
        return if (changed == 1) next else null
    }

    fun authenticatedUser(accessToken: String): UUID? {
        if (!TOKEN.matches(accessToken)) return null
        return connection().use { db -> authenticatedUser(db, accessToken, false) }
    }

    /** A protected read can retain these row locks through its authorization transaction. */
    internal fun authenticatedUser(db: Connection, accessToken: String, lock: Boolean): UUID? {
        if (!TOKEN.matches(accessToken)) return null
        val now = Timestamp.from(clock.instant())
        return db.prepareStatement("""
                SELECT s.user_id FROM sessions s JOIN users u ON u.id = s.user_id
                WHERE s.access_token_hash = ? AND s.revoked_at IS NULL AND s.access_expires_at > ? AND s.expires_at > ?
                  AND u.disabled_at IS NULL AND u.deleted_at IS NULL
            """.trimIndent() + if (lock) " FOR SHARE OF s,u" else "").use { sql ->
            sql.setString(1, hash(accessToken)); sql.setTimestamp(2, now); sql.setTimestamp(3, now)
            sql.executeQuery().use { rows -> if (rows.next()) rows.getObject(1, UUID::class.java) else null }
        }
    }

    fun logout(accessToken: String): Boolean {
        if (!TOKEN.matches(accessToken)) return false
        val now = Timestamp.from(clock.instant())
        return connection().use { db ->
            db.prepareStatement("""
                UPDATE sessions s SET revoked_at = ?
                WHERE s.access_token_hash = ? AND s.revoked_at IS NULL AND s.access_expires_at > ? AND s.expires_at > ?
                  AND EXISTS (SELECT 1 FROM users u WHERE u.id = s.user_id AND u.disabled_at IS NULL AND u.deleted_at IS NULL)
            """.trimIndent()).use { sql ->
                sql.setTimestamp(1, now); sql.setString(2, hash(accessToken)); sql.setTimestamp(3, now); sql.setTimestamp(4, now)
                sql.executeUpdate() == 1
            }
        }
    }

    private fun <T> transaction(block: (Connection) -> T): T = connection().use { db ->
        db.autoCommit = false
        try { block(db).also { db.commit() } } catch (failure: Throwable) { db.rollback(); throw failure }
    }

    companion object {
        private val EMAIL = Regex("^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9](?:[a-z0-9.-]*[a-z0-9])?\\.[a-z]{2,63}$")
        private val TOKEN = Regex("^[A-Za-z0-9_-]{43}$")
        private const val CHALLENGE_SECONDS = 600L
        private const val ACCESS_SECONDS = 900L
        private const val REFRESH_SECONDS = 7L * 24 * 60 * 60
    }
}
