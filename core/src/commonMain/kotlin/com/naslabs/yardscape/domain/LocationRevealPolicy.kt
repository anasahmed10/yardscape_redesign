package com.naslabs.yardscape.domain

/** Safe, address-free decision categories used by both authorization and auditing. */
enum class LocationRevealDecision { ALLOWED, INACTIVE_EVENT, EXPIRED, NOT_ACCEPTED, REVOKED, BLOCKED }

object LocationRevealPolicy {
    fun canRevealExactLocation(
        event: YardSaleEvent,
        rsvp: Rsvp?,
        nowEpochMillis: Long,
        blocked: Boolean = false,
    ): Boolean = canRevealExactLocation(event.id, event.status, event.saleWindow.endsAtEpochMillis, rsvp, nowEpochMillis, blocked)

    /** Decide access using public event state before loading any protected location. */
    fun canRevealExactLocation(
        eventId: String,
        status: EventStatus,
        endsAtEpochMillis: Long,
        rsvp: Rsvp?,
        nowEpochMillis: Long,
        blocked: Boolean = false,
    ): Boolean = decision(eventId, status, endsAtEpochMillis, rsvp, nowEpochMillis, blocked) == LocationRevealDecision.ALLOWED

    fun decision(
        eventId: String,
        status: EventStatus,
        endsAtEpochMillis: Long,
        rsvp: Rsvp?,
        nowEpochMillis: Long,
        blocked: Boolean = false,
    ): LocationRevealDecision = when {
        status != EventStatus.PUBLISHED -> LocationRevealDecision.INACTIVE_EVENT
        nowEpochMillis >= endsAtEpochMillis -> LocationRevealDecision.EXPIRED
        blocked -> LocationRevealDecision.BLOCKED
        rsvp == null || rsvp.eventId != eventId -> LocationRevealDecision.NOT_ACCEPTED
        rsvp.locationVisibility == LocationVisibility.REVOKED -> LocationRevealDecision.REVOKED
        rsvp.locationVisibility == LocationVisibility.EXPIRED -> LocationRevealDecision.EXPIRED
        rsvp.status != RsvpStatus.ACCEPTED || rsvp.locationVisibility != LocationVisibility.RSVP_ACCEPTED -> LocationRevealDecision.NOT_ACCEPTED
        else -> LocationRevealDecision.ALLOWED
    }

    fun exactLocationFor(
        event: YardSaleEvent,
        rsvp: Rsvp?,
        nowEpochMillis: Long,
    ): ExactAddress? =
        if (canRevealExactLocation(event, rsvp, nowEpochMillis)) {
            event.location.exactAddress
        } else {
            null
        }
}
