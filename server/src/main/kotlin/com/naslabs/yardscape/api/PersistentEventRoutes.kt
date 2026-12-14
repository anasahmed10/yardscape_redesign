package com.naslabs.yardscape.api

import com.naslabs.yardscape.DevelopmentAuthService
import com.naslabs.yardscape.authenticatedUser
import com.naslabs.yardscape.bearerToken
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import java.util.UUID

/** Persistent routes derive identities exclusively from the authenticated session. */
internal fun Route.persistentEventApi(store: PersistentEventRepository, auth: DevelopmentAuthService) {
    get("/events") {
        val hasCredentials = call.request.headers[HttpHeaders.Authorization] != null
        val viewer = if (hasCredentials) call.authenticatedUser(auth) ?: return@get call.unauthorized() else null
        if (hasCredentials) call.noStore()
        call.respondJson(store.publicPreviews(viewer).toJsonArray { it.toJson() })
    }
    get("/events/{id}") {
        val hasCredentials = call.request.headers[HttpHeaders.Authorization] != null
        val viewer = if (hasCredentials) call.authenticatedUser(auth) ?: return@get call.unauthorized() else null
        if (hasCredentials) call.noStore()
        val id = call.eventUuid() ?: return@get call.notFound()
        val detail = store.publicDetail(id, viewer) ?: return@get call.notFound()
        call.respondJson(detail.toJson())
    }
    get("/host/events") {
        call.noStore()
        val host = call.authenticatedUser(auth) ?: return@get call.unauthorized()
        call.respondJson(store.hostEvents(host).toJsonArray { it.toJson() })
    }
    post("/events") {
        call.noStore()
        val host = call.authenticatedUser(auth) ?: return@post call.unauthorized()
        val title = call.request.queryParameters["title"] ?: "Untitled yard sale"
        if (!validPublicText(title, 120, false)) return@post call.badRequest()
        call.respondJson(store.createDraft(host, title).toJson(), HttpStatusCode.Created)
    }
    patch("/events/{id}") {
        call.noStore()
        val host = call.authenticatedUser(auth) ?: return@patch call.unauthorized()
        val id = call.eventUuid() ?: return@patch call.notFound()
        val title = call.request.queryParameters["title"]
        val description = call.request.queryParameters["description"]
        if ((title != null && !validPublicText(title, 120, false)) ||
            (description != null && !validPublicText(description, 2000, true))) return@patch call.badRequest()
        val updated = store.update(host, id, title, description) ?: return@patch call.notFound()
        call.respondJson(updated.toJson())
    }
    post("/events/{id}/cancel") {
        call.noStore()
        val host = call.authenticatedUser(auth) ?: return@post call.unauthorized()
        val id = call.eventUuid() ?: return@post call.notFound()
        if (!store.cancel(host, id)) return@post call.notFound()
        call.respondJson("""{"status":"cancelled"}""")
    }
    post("/events/{id}/rsvps") {
        call.noStore()
        val shopper = call.authenticatedUser(auth) ?: return@post call.unauthorized()
        val id = call.eventUuid() ?: return@post call.notFound()
        val rsvp = store.submitRsvp(id, shopper) ?: return@post call.respondText("RSVP unavailable", status = HttpStatusCode.Conflict)
        call.respondJson(rsvp.toDto().toJson())
    }
    delete("/events/{id}/rsvps/me") {
        call.noStore()
        val shopper = call.authenticatedUser(auth) ?: return@delete call.unauthorized()
        val id = call.eventUuid() ?: return@delete call.notFound()
        if (!store.cancelRsvp(id, shopper)) return@delete call.notFound()
        call.respondJson("""{"status":"cancelled"}""")
    }
    get("/events/{id}/location") {
        call.noStore()
        when (val result = store.exactLocation(call.eventUuid(), auth, call.bearerToken())) {
            is RevealResult.Allowed -> call.respondJson(result.location.toProtectedDto().toJson())
            RevealResult.Unauthenticated -> call.unauthorized()
            RevealResult.NotFound -> call.notFound()
            RevealResult.Unavailable -> call.respondText("Location unavailable", status = HttpStatusCode.Forbidden)
        }
    }
}

private fun validPublicText(value: String, maxLength: Int, allowEmpty: Boolean): Boolean =
    value.length <= maxLength && (allowEmpty || value.isNotBlank()) && value.none { it.code < 0x20 }

private fun ApplicationCall.eventUuid(): UUID? = parameters["id"]?.let { runCatching { UUID.fromString(it) }.getOrNull() }
private fun ApplicationCall.noStore() { response.headers.append(HttpHeaders.CacheControl, "no-store") }
private suspend fun ApplicationCall.unauthorized() = respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
private suspend fun ApplicationCall.notFound() = respondText("Not found", status = HttpStatusCode.NotFound)
private suspend fun ApplicationCall.badRequest() = respondText("Invalid request", status = HttpStatusCode.BadRequest)
