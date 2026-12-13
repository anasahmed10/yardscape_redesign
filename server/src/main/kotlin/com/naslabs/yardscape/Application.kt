package com.naslabs.yardscape

import com.naslabs.yardscape.api.eventApi
import com.naslabs.yardscape.api.PersistentEventRepository
import com.naslabs.yardscape.api.persistentEventApi
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.response.*
import io.ktor.server.routing.*

fun main() {
    val environment = System.getenv()
    validateStorageMode(environment)
    val config = developmentAuthConfig(environment)
    val devAuth = config?.let { DevelopmentAuthService(it.database) }
    val devKey = config?.devKey
    val persistent = persistentStorageConfig(environment, devAuth != null)?.let { PersistentEventRepository(it) }
    val host = if (devAuth != null) "127.0.0.1" else "0.0.0.0"
    embeddedServer(Netty, port = 8080, host = host) { module(devAuth, devKey, persistent) }
        .start(wait = true)
}

internal class DevelopmentAuthConfig(val database: DatabaseConfig, val devKey: String)

internal fun persistentStorageConfig(environment: Map<String, String>, authEnabled: Boolean): DatabaseConfig? {
    if (environment["YARDSCAPE_STORAGE_MODE"] != "persistent") return null
    check(authEnabled) { "Persistent event mode requires loopback development authentication" }
    return DatabaseConfig.fromEnvironment(environment)
}

internal fun developmentAuthConfig(environment: Map<String, String>): DevelopmentAuthConfig? =
    when (environment["YARDSCAPE_DEV_AUTH"] ?: "disabled") {
        "disabled" -> null
        "enabled" -> {
            val key = environment["YARDSCAPE_DEV_AUTH_KEY"]
                ?.takeIf { it.matches(Regex("^[A-Za-z0-9_-]{32,128}$")) }
                ?: error("YARDSCAPE_DEV_AUTH_KEY must be 32–128 URL-safe characters")
            DevelopmentAuthConfig(DatabaseConfig.fromEnvironment(environment), key)
        }
        else -> error("YARDSCAPE_DEV_AUTH must be enabled or disabled")
    }

fun Application.module() = module(null, null)

internal fun Application.module(auth: DevelopmentAuthService?, devKey: String?, persistent: PersistentEventRepository? = null) {
    routing {
        developmentAuthRoutes(auth, devKey)
        get("/") {
            call.respondText(sayHello("Ktor"))
        }
        if (persistent == null) eventApi() else persistentEventApi(persistent, requireNotNull(auth))
    }
}
