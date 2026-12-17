package com.mobiscroll.connect.models;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.mobiscroll.connect.Provider;

/**
 * A changed calendar event in a {@link WebhookDelivery}: a {@link CalendarEvent} plus {@link #getChangeType()}.
 *
 * <p>Deliveries carry {@code conference} as an object. {@code verifyWebhook} converts it, so
 * {@link #getConference()} is the join URL and {@link #getConferenceData()} the REST shape.
 *
 * <p>Deleted Microsoft, Apple and CalDAV events arrive as placeholders without {@code original} (and, in
 * deliveries sent before Connect 1.6.1, without {@code calendarId}); rely only on {@link #getId()},
 * {@link #getProvider()}, {@link #getCalendarId()} and {@link #getChangeType()} for a deleted event.
 *
 * <p>A series master has {@link #getRecurrence()}, as in a list with {@code singleEvents(false)}; a deleted
 * master has none ({@code null}).
 */
public final class WebhookEvent extends CalendarEvent {

    /** {@code "created"}, {@code "updated"} or {@code "deleted"}. */
    private final String changeType;

    /** The 1.7.x constructor, kept as it was: {@link #getRecurrence()} is {@code null}. */
    public WebhookEvent(
            String id,
            Provider provider,
            String calendarId,
            String recurringEventId,
            String title,
            String location,
            OffsetDateTime start,
            OffsetDateTime end,
            Boolean allDay,
            String color,
            List<Attendee> attendees,
            Map<String, Object> custom,
            String conference,
            String availability,
            String privacy,
            String status,
            String link,
            JsonNode original,
            String description,
            Map<String, Object> conferenceData,
            String lastModified,
            String changeType) {
        this(id, provider, calendarId, recurringEventId, title, location, start, end, allDay, color, attendees,
                custom, conference, availability, privacy, status, link, original, description, conferenceData,
                lastModified, changeType, null);
    }

    @JsonCreator
    public WebhookEvent(
            @JsonProperty("id") String id,
            @JsonProperty("provider") Provider provider,
            @JsonProperty("calendarId") String calendarId,
            @JsonProperty("recurringEventId") String recurringEventId,
            @JsonProperty("title") String title,
            @JsonProperty("location") String location,
            @JsonProperty("start") OffsetDateTime start,
            @JsonProperty("end") OffsetDateTime end,
            @JsonProperty("allDay") Boolean allDay,
            @JsonProperty("color") String color,
            @JsonProperty("attendees") List<Attendee> attendees,
            @JsonProperty("custom") Map<String, Object> custom,
            @JsonProperty("conference") String conference,
            @JsonProperty("availability") String availability,
            @JsonProperty("privacy") String privacy,
            @JsonProperty("status") String status,
            @JsonProperty("link") String link,
            @JsonProperty("original") JsonNode original,
            @JsonProperty("description") String description,
            @JsonProperty("conferenceData") Map<String, Object> conferenceData,
            @JsonProperty("lastModified") String lastModified,
            @JsonProperty("changeType") String changeType,
            @JsonProperty("recurrence") EventRecurrence recurrence) {
        super(id, provider, calendarId, recurringEventId, title, location, start, end, allDay, color, attendees,
                custom, conference, availability, privacy, status, link, original, description, conferenceData,
                lastModified, recurrence);
        this.changeType = changeType;
    }

    /** {@code "created"}, {@code "updated"} or {@code "deleted"}. */
    public String getChangeType() { return changeType; }
}
