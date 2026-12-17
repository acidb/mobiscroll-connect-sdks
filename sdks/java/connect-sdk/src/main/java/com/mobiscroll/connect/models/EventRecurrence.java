package com.mobiscroll.connect.models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * The rule of a recurring series as the API returns it, in {@link CalendarEvent#getRecurrence()} of a series
 * master. Occurrences and single events have none ({@code null}); an occurrence's
 * {@link CalendarEvent#getRecurringEventId()} names its series.
 *
 * <p>{@link #getFrequency()} is {@code null} for a rule that repeats more often than daily (made outside
 * Connect); {@link #isLossy()} is then {@code true}. {@link #getExceptions()} holds the original start of every
 * deleted or changed occurrence of the whole series, {@code "YYYYMMDDTHHMMSSZ"} in UTC (UTC midnight for an
 * all-day series), ascending, kept as the strings the API sends and not parsed; it is an empty list when there
 * are none. {@link #isLossy()} is {@code true} when the provider's rule has a part no field describes (the full
 * rule is in the event's {@link CalendarEvent#getOriginal()}), or when {@link #getExceptions()} may be
 * incomplete because the series could not be read. Updating with the {@link #toRule()} of a lossy recurrence is
 * rejected with a {@link com.mobiscroll.connect.exceptions.ValidationException}.
 *
 * <p>Immutable; lists are unmodifiable. Available from version 1.8.0. Fields the API adds later are ignored.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class EventRecurrence {

    private final String frequency;
    private final Integer interval;
    private final Integer count;
    private final String until;
    private final List<String> byDay;
    private final List<Integer> byMonthDay;
    private final List<Integer> byMonth;
    private final List<Integer> bySetPos;
    private final String weekStart;
    private final List<String> exceptions;
    private final boolean lossy;

    @JsonCreator
    public EventRecurrence(
            @JsonProperty("frequency") String frequency,
            @JsonProperty("interval") Integer interval,
            @JsonProperty("count") Integer count,
            @JsonProperty("until") String until,
            @JsonProperty("byDay") List<String> byDay,
            @JsonProperty("byMonthDay") List<Integer> byMonthDay,
            @JsonProperty("byMonth") List<Integer> byMonth,
            @JsonProperty("bySetPos") List<Integer> bySetPos,
            @JsonProperty("weekStart") String weekStart,
            @JsonProperty("exceptions") List<String> exceptions,
            @JsonProperty("lossy") Boolean lossy) {
        this.frequency = frequency;
        this.interval = interval;
        this.count = count;
        this.until = until;
        this.byDay = copyOrNull(byDay);
        this.byMonthDay = copyOrNull(byMonthDay);
        this.byMonth = copyOrNull(byMonth);
        this.bySetPos = copyOrNull(bySetPos);
        this.weekStart = weekStart;
        this.exceptions = exceptions == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(new ArrayList<>(exceptions));
        this.lossy = Boolean.TRUE.equals(lossy);
    }

    private static <T> List<T> copyOrNull(List<T> list) {
        return list == null ? null : Collections.unmodifiableList(new ArrayList<>(list));
    }

    /** {@code "DAILY"}, {@code "WEEKLY"}, {@code "MONTHLY"} or {@code "YEARLY"}; {@code null} for a rule that repeats more often than daily. */
    public String getFrequency() { return frequency; }
    public Integer getInterval() { return interval; }
    public Integer getCount() { return count; }
    /** {@code "YYYYMMDDTHHMMSSZ"} in UTC, or a date, {@code "YYYYMMDD"}. */
    public String getUntil() { return until; }
    /** Weekday codes; in a monthly or yearly rule a code can carry an ordinal, such as {@code "2TU"} or {@code "-1FR"}. */
    public List<String> getByDay() { return byDay; }
    public List<Integer> getByMonthDay() { return byMonthDay; }
    public List<Integer> getByMonth() { return byMonth; }
    public List<Integer> getBySetPos() { return bySetPos; }
    /** First day of the week, {@code "MO"} ... {@code "SU"}. */
    public String getWeekStart() { return weekStart; }
    /**
     * The original start of every deleted or changed occurrence of the series, {@code "YYYYMMDDTHHMMSSZ"} in UTC,
     * as strings that are not parsed; an empty list when there are none.
     */
    public List<String> getExceptions() { return exceptions; }
    /** {@code true} when the rule has a part no field describes, or {@link #getExceptions()} may be incomplete. */
    public boolean isLossy() { return lossy; }

    /**
     * The rule part of this recurrence (without {@link #getExceptions()} and {@link #isLossy()}) as a
     * {@link RecurrenceRule}, so a returned recurrence can be sent back as the {@code recurrence} of an
     * {@link EventUpdateData}: the same rule leaves the series and its exceptions untouched. The result shares
     * no mutable state with this recurrence.
     */
    public RecurrenceRule toRule() {
        return new RecurrenceRule(frequency, interval, count, until,
                mutableCopyOrNull(byDay), mutableCopyOrNull(byMonthDay), mutableCopyOrNull(byMonth),
                mutableCopyOrNull(bySetPos), weekStart);
    }

    private static <T> List<T> mutableCopyOrNull(List<T> list) {
        return list == null ? null : new ArrayList<>(list);
    }
}
