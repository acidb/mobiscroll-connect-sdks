package com.mobiscroll.connect.models;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.mobiscroll.connect.Provider;

/** A calendar event resource. Not final only so {@link WebhookEvent} can add the delivery's change type. */
public class CalendarEvent {

    private final String id;
    private final Provider provider;
    private final String calendarId;
    private final String recurringEventId;
    private final String title;
    private final String location;
    private final OffsetDateTime start;
    private final OffsetDateTime end;
    private final Boolean allDay;
    private final String color;
    private final List<Attendee> attendees;
    private final Map<String, Object> custom;
    private final String conference;
    /** {@code "busy"} or {@code "free"}. */
    private final String availability;
    /** {@code "public"}, {@code "private"}, or {@code "confidential"}. */
    private final String privacy;
    /** {@code "confirmed"}, {@code "tentative"}, or {@code "cancelled"}. */
    private final String status;
    private final String link;
    private final JsonNode original;
    private final String description;
    /** Provider-specific conference metadata; keys vary per provider. */
    private final Map<String, Object> conferenceData;
    /** ISO 8601 timestamp of the last modification. */
    private final String lastModified;
    private final EventRecurrence recurrence;
    private final Map<String, Object> additional = new HashMap<>();

    /** The 1.7.x constructor, kept as it was: {@link #getRecurrence()} is {@code null}. */
    public CalendarEvent(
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
            String lastModified) {
        this(id, provider, calendarId, recurringEventId, title, location, start, end, allDay, color, attendees,
                custom, conference, availability, privacy, status, link, original, description, conferenceData,
                lastModified, null);
    }

    @JsonCreator
    public CalendarEvent(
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
            @JsonProperty("recurrence") EventRecurrence recurrence) {
        this.id = id;
        this.provider = provider;
        this.calendarId = calendarId;
        this.recurringEventId = recurringEventId;
        this.title = title;
        this.location = location;
        this.start = start;
        this.end = end;
        this.allDay = allDay;
        this.color = color;
        this.attendees = attendees;
        this.custom = custom;
        this.conference = conference;
        this.availability = availability;
        this.privacy = privacy;
        this.status = status;
        this.link = link;
        this.original = original;
        this.description = description;
        this.conferenceData = conferenceData;
        this.lastModified = lastModified;
        this.recurrence = recurrence;
    }

    public String getId() { return id; }
    public Provider getProvider() { return provider; }
    public String getCalendarId() { return calendarId; }
    /** ID of the recurring series this instance belongs to, if applicable. */
    public String getRecurringEventId() { return recurringEventId; }
    public String getTitle() { return title; }
    public String getLocation() { return location; }
    public OffsetDateTime getStart() { return start; }
    public OffsetDateTime getEnd() { return end; }
    public Boolean getAllDay() { return allDay; }
    public String getColor() { return color; }
    public List<Attendee> getAttendees() { return attendees; }
    public Map<String, Object> getCustom() { return custom; }
    public String getConference() { return conference; }
    public String getAvailability() { return availability; }
    public String getPrivacy() { return privacy; }
    public String getStatus() { return status; }
    public String getLink() { return link; }
    public JsonNode getOriginal() { return original; }
    /** Event description or notes. */
    public String getDescription() { return description; }
    /** Provider-specific conference metadata; use it for details beyond {@link #getConference()}. */
    public Map<String, Object> getConferenceData() { return conferenceData; }
    /** ISO 8601 timestamp of the last modification, e.g. {@code 2026-03-10T13:36:08.000Z}. */
    public String getLastModified() { return lastModified; }

    /**
     * The rule of a recurring series, set on a series master: in a list with {@code singleEvents(false)} (also
     * with {@code eventIds}), in what {@code events().create} and {@code events().update} return, and in a webhook
     * delivery (a deleted master has none). {@code null} on an occurrence and on a single event;
     * {@link #getRecurringEventId()} names the series of an occurrence. With {@code updateMode("following")} on an
     * occurrence, {@code events().update} returns the new series, which has a new ID. Available from version 1.8.0.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public EventRecurrence getRecurrence() { return recurrence; }

    @JsonAnyGetter
    public Map<String, Object> getAdditional() { return additional; }

    @JsonAnySetter
    public void setAdditional(String key, Object value) { additional.put(key, value); }
}
