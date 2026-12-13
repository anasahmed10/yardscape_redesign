package com.naslabs.yardscape

import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.header
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respondText
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import java.security.MessageDigest
import java.util.UUID

internal fun Route.developmentAuthRoutes(auth: DevelopmentAuthService?, devKey: String?) {
    post("/auth/challenges") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        if (auth == null) return@post call.respondText("Development authentication is unavailable", status = HttpStatusCode.ServiceUnavailable)
        val email = call.receiveParameters()["email"].orEmpty()
        val id = auth.issueChallenge(email)
            ?: return@post call.respondText("Invalid request", status = HttpStatusCode.BadRequest)
        call.respondAuthJson("""{"challengeId":"$id"}""", HttpStatusCode.Accepted)
    }
    if (auth == null) return
    require(!devKey.isNullOrBlank())

    get("/auth/dev/challenges/{id}") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        val supplied = call.request.header("X-Yardscape-Dev-Key").orEmpty()
        if (!MessageDigest.isEqual(devKey.toByteArray(), supplied.toByteArray())) {
            return@get call.respondText("Forbidden", status = HttpStatusCode.Forbidden)
        }
        val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val code = id?.let(auth::delivery) ?: return@get call.respondText("Not found", status = HttpStatusCode.NotFound)
        call.respondAuthJson("""{"code":"$code"}""")
    }

    post("/auth/challenges/{id}/consume") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        val id = call.parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        val code = call.receiveParameters()["code"].orEmpty()
        val tokens = id?.let { auth.consume(it, code) } ?: return@post call.respondAuthUnauthorized()
        call.respondTokens(tokens)
    }
    post("/auth/refresh") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        val tokens = auth.refresh(call.receiveParameters()["refreshToken"].orEmpty())
            ?: return@post call.respondAuthUnauthorized()
        call.respondTokens(tokens)
    }
    get("/auth/me") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        val user = call.authenticatedUser(auth) ?: return@get call.respondAuthUnauthorized()
        call.respondAuthJson("""{"userId":"$user"}""")
    }
    post("/auth/logout") {
        call.response.headers.append(HttpHeaders.CacheControl, "no-store")
        if (!auth.logout(call.bearerToken().orEmpty())) return@post call.respondAuthUnauthorized()
        call.respond(HttpStatusCode.NoContent)
    }
}

/** Server-side identity lookup for protected routes; never trust caller-supplied user IDs. */
internal fun ApplicationCall.authenticatedUser(auth: DevelopmentAuthService): UUID? =
    bearerToken()?.let(auth::authenticatedUser)

internal fun ApplicationCall.bearerToken(): String? {
    val authorization = request.header(HttpHeaders.Authorization) ?: return null
    return if (authorization.startsWith("Bearer ", ignoreCase = true)) authorization.substring(7) else null
}

private suspend fun ApplicationCall.respondAuthJson(body: String, status: HttpStatusCode = HttpStatusCode.OK) =
    respondText(body, ContentType.Application.Json, status)

private suspend fun ApplicationCall.respondTokens(tokens: AuthTokens) =
    respondAuthJson("""{"accessToken":"${tokens.accessToken}","refreshToken":"${tokens.refreshToken}"}""")

private suspend fun ApplicationCall.respondAuthUnauthorized() =
    respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
