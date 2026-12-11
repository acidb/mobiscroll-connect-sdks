package com.mobiscroll.connect.models;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.mobiscroll.connect.Provider;

/**
 * Payload for {@code Events.update}. Includes the event id; other fields are optional patches.
 *
 * <p>For an occurrence of a recurring series, set {@code recurringEventId} and {@code updateMode}.
 * {@code updateMode("following")} splits the series at the occurrence, and the returned event is the new
 * series, with a new ID.
 *
 * <p>{@code recurrence} replaces the whole rule of a series, and leaving it unset keeps the rule. An update
 * cannot turn a series into a single event: delete the series and create the event again. A returned
 * {@link EventRecurrence} can be sent back as {@code recurrence} with its {@link EventRecurrence#toRule()}.
 *
 * <p>A field left unset is left out of the request and the API keeps its value. To remove a value, name the
 * field with {@link Builder#clear(EventField...)}.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class EventUpdateData {

    private final Provider provider;
    private final String calendarId;
    private final String eventId;
    private final String recurringEventId;
    private final String updateMode;
    private final String title;
    private final String description;
    private final String location;
    private final OffsetDateTime start;
    private final OffsetDateTime end;
    private final Boolean allDay;
    private final List<String> attendees;
    private final RecurrenceRule recurrence;
    private final Map<String, Object> custom;
    private final String availability;
    private final String privacy;
    private final String status;
    /** Conference meeting URL. */
    private final String conference;
    private final EventConferenceData conferenceData;
    private final Set<EventField> clear;

    private EventUpdateData(Builder b) {
        this.provider = Objects.requireNonNull(b.provider, "provider");
        this.calendarId = Objects.requireNonNull(b.calendarId, "calendarId");
        this.eventId = Objects.requireNonNull(b.eventId, "eventId");
        this.recurringEventId = b.recurringEventId;
        this.updateMode = b.updateMode;
        this.clear = b.clear.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(EnumSet.copyOf(b.clear));
        // A field named in clear() is removed even when it was also set: it is written once, as null.
        this.title = b.clear.contains(EventField.TITLE) ? null : b.title;
        this.description = b.clear.contains(EventField.DESCRIPTION) ? null : b.description;
        this.location = b.clear.contains(EventField.LOCATION) ? null : b.location;
        this.start = b.start;
        this.end = b.end;
        this.allDay = b.allDay;
        this.attendees = b.clear.contains(EventField.ATTENDEES) ? null : b.attendees;
        this.recurrence = b.recurrence;
        this.custom = b.clear.contains(EventField.CUSTOM) ? null : b.custom;
        this.availability = b.clear.contains(EventField.AVAILABILITY) ? null : b.availability;
        this.privacy = b.clear.contains(EventField.PRIVACY) ? null : b.privacy;
        this.status = b.clear.contains(EventField.STATUS) ? null : b.status;
        this.conference = b.clear.contains(EventField.CONFERENCE) ? null : b.conference;
        this.conferenceData = b.conferenceData;
    }

    @JsonProperty("provider")         public Provider getProvider() { return provider; }
    @JsonProperty("calendarId")       public String getCalendarId() { return calendarId; }
    @JsonProperty("eventId")          public String getEventId() { return eventId; }
    /** ID of the recurring event series this instance belongs to. */
    @JsonProperty("recurringEventId") public String getRecurringEventId() { return recurringEventId; }
    /** How to update recurring instances: {@code "this"}, {@code "following"}, or {@code "all"}. */
    @JsonProperty("updateMode")       public String getUpdateMode() { return updateMode; }
    @JsonProperty("title")            public String getTitle() { return title; }
    @JsonProperty("description")      public String getDescription() { return description; }
    @JsonProperty("location")         public String getLocation() { return location; }
    @JsonProperty("start")            public OffsetDateTime getStart() { return start; }
    @JsonProperty("end")              public OffsetDateTime getEnd() { return end; }
    @JsonProperty("allDay")           public Boolean getAllDay() { return allDay; }
    @JsonProperty("attendees")        public List<String> getAttendees() { return attendees; }
    /** The rule that replaces the series' whole rule; {@code null} keeps it. */
    @JsonProperty("recurrence")       public RecurrenceRule getRecurrence() { return recurrence; }
    @JsonProperty("custom")           public Map<String, Object> getCustom() { return custom; }
    @JsonProperty("availability")     public String getAvailability() { return availability; }
    @JsonProperty("privacy")          public String getPrivacy() { return privacy; }
    @JsonProperty("status")           public String getStatus() { return status; }
    /** Conference meeting URL to attach to the event. */
    @JsonProperty("conference") public String getConference() { return conference; }
    /** Conference options, e.g. {@code autoGenerate(true)} to create a provider meeting link. */
    @JsonProperty("conferenceData") public EventConferenceData getConferenceData() { return conferenceData; }

    /** The fields this update removes, named in {@link Builder#clear(EventField...)}. */
    @JsonIgnore
    public Set<EventField> getClear() { return clear; }

    /** The removed fields as the request body carries them: each one as {@code null}, after the other properties. */
    @JsonAnyGetter
    @JsonInclude(JsonInclude.Include.ALWAYS)
    Map<String, Object> clearedAsNull() {
        Map<String, Object> nulls = new LinkedHashMap<>();
        for (EventField field : clear) nulls.put(field.wireName(), null);
        return nulls;
    }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private Provider provider;
        private String calendarId;
        private String eventId;
        private String recurringEventId;
        private String updateMode;
        private String title;
        private String description;
        private String location;
        private OffsetDateTime start;
        private OffsetDateTime end;
        private Boolean allDay;
        private List<String> attendees;
        private RecurrenceRule recurrence;
        private Map<String, Object> custom;
        private String availability;
        private String privacy;
        private String status;
        private String conference;
        private EventConferenceData conferenceData;
        private final Set<EventField> clear = EnumSet.noneOf(EventField.class);

        public Builder provider(Provider v)           { this.provider = v; return this; }
        public Builder calendarId(String v)           { this.calendarId = v; return this; }
        public Builder eventId(String v)              { this.eventId = v; return this; }
        public Builder recurringEventId(String v)     { this.recurringEventId = v; return this; }
        public Builder updateMode(String v)           { this.updateMode = v; return this; }
        public Builder title(String v)                { this.title = v; return this; }
        public Builder description(String v)          { this.description = v; return this; }
        public Builder location(String v)             { this.location = v; return this; }
        public Builder start(OffsetDateTime v)        { this.start = v; return this; }
        public Builder end(OffsetDateTime v)          { this.end = v; return this; }
        public Builder allDay(Boolean v)              { this.allDay = v; return this; }
        public Builder attendees(List<String> v)      { this.attendees = v; return this; }
        public Builder recurrence(RecurrenceRule v)   { this.recurrence = v; return this; }
        public Builder custom(Map<String, Object> v)  { this.custom = v; return this; }
        public Builder availability(String v)         { this.availability = v; return this; }
        public Builder privacy(String v)              { this.privacy = v; return this; }
        public Builder status(String v)               { this.status = v; return this; }
        public Builder conference(String v) { this.conference = v; return this; }
        public Builder conferenceData(EventConferenceData v) { this.conferenceData = v; return this; }

        /**
         * Names fields whose values the update removes. Each is sent as {@code null}, and a field that is also set is
         * still removed. Calling it again adds to the fields already named.
         */
        public Builder clear(EventField... fields) {
            this.clear.addAll(Arrays.asList(Objects.requireNonNull(fields, "fields")));
            return this;
        }

        public EventUpdateData build() { return new EventUpdateData(this); }
    }
}
