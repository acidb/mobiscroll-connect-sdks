package com.mobiscroll.connect.models;

/**
 * A field of an event that an update can remove, named in {@link EventUpdateData.Builder#clear(EventField...)}.
 *
 * <p>The API removes the value of the title, description, location, attendees and custom data, sets the
 * availability back to {@code "busy"}, the privacy to the calendar provider's default and the status to
 * {@code "confirmed"}, and removes the conference link on Google, Apple and CalDAV (Microsoft keeps its online
 * meeting).
 */
public enum EventField {
    TITLE("title"),
    DESCRIPTION("description"),
    LOCATION("location"),
    ATTENDEES("attendees"),
    CUSTOM("custom"),
    AVAILABILITY("availability"),
    PRIVACY("privacy"),
    STATUS("status"),
    CONFERENCE("conference");

    private final String wireName;

    EventField(String wireName) { this.wireName = wireName; }

    /** The name the field has in the request body. */
    public String wireName() { return wireName; }
}
