package com.naslabs.yardscape.domain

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
    ): Boolean =
        !blocked && status == EventStatus.PUBLISHED &&
            nowEpochMillis < endsAtEpochMillis &&
            rsvp != null &&
            rsvp.eventId == eventId &&
            rsvp.status == RsvpStatus.ACCEPTED &&
            rsvp.locationVisibility == LocationVisibility.RSVP_ACCEPTED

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
