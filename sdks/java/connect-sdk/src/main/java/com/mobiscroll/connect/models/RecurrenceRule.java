package com.mobiscroll.connect.models;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * A recurrence rule to write, as the {@code recurrence} of {@link EventCreateData} and
 * {@link EventUpdateData}. Every field means what the same part of an RFC 5545 {@code RRULE} means, on every
 * provider; a rule a provider cannot store exactly is rejected with a
 * {@link com.mobiscroll.connect.exceptions.ValidationException} whose {@code getReason()} is
 * {@code "recurrence_unsupported"}.
 *
 * <p>{@code frequency} is required: {@code "DAILY"}, {@code "WEEKLY"}, {@code "MONTHLY"} or {@code "YEARLY"}.
 * {@code count} (the number of occurrences) and {@code until} (the last possible date-time,
 * {@code "YYYYMMDDTHHMMSSZ"} in UTC, or a date, {@code "YYYYMMDD"}) cannot be combined. {@code byDay} holds
 * weekday codes ({@code "MO"} ... {@code "SU"}); in a {@code "MONTHLY"} or {@code "YEARLY"} rule a code can
 * carry an ordinal, for example {@code "2TU"} or {@code "-1FR"}. {@code bySetPos} picks occurrences from the
 * set the other {@code by...} fields select in each period, for example {@code List.of(-1)} for the last one.
 * {@code weekStart} is the first day of the week ({@code "MO"} ... {@code "SU"}); {@code null} is
 * {@code "MO"}. {@code bySetPos} and {@code weekStart} are available from version 1.8.0.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public final class RecurrenceRule {

    private final String frequency;
    private final Integer interval;
    private final Integer count;
    private final String until;
    private final List<String> byDay;
    private final List<Integer> byMonthDay;
    private final List<Integer> byMonth;
    private final List<Integer> bySetPos;
    private final String weekStart;

    /** The 1.7.x constructor, kept as it was: {@code bySetPos} and {@code weekStart} are {@code null}. */
    public RecurrenceRule(
            String frequency,
            Integer interval,
            Integer count,
            String until,
            List<String> byDay,
            List<Integer> byMonthDay,
            List<Integer> byMonth) {
        this(frequency, interval, count, until, byDay, byMonthDay, byMonth, null, null);
    }

    @JsonCreator
    public RecurrenceRule(
            @JsonProperty("frequency") String frequency,
            @JsonProperty("interval") Integer interval,
            @JsonProperty("count") Integer count,
            @JsonProperty("until") String until,
            @JsonProperty("byDay") List<String> byDay,
            @JsonProperty("byMonthDay") List<Integer> byMonthDay,
            @JsonProperty("byMonth") List<Integer> byMonth,
            @JsonProperty("bySetPos") List<Integer> bySetPos,
            @JsonProperty("weekStart") String weekStart) {
        this.frequency = frequency;
        this.interval = interval;
        this.count = count;
        this.until = until;
        this.byDay = byDay;
        this.byMonthDay = byMonthDay;
        this.byMonth = byMonth;
        this.bySetPos = bySetPos;
        this.weekStart = weekStart;
    }

    private RecurrenceRule(Builder b) {
        this(b.frequency, b.interval, b.count, b.until, b.byDay, b.byMonthDay, b.byMonth, b.bySetPos, b.weekStart);
    }

    public String getFrequency() { return frequency; }
    public Integer getInterval() { return interval; }
    public Integer getCount() { return count; }
    public String getUntil() { return until; }
    public List<String> getByDay() { return byDay; }
    public List<Integer> getByMonthDay() { return byMonthDay; }
    public List<Integer> getByMonth() { return byMonth; }
    /** Positions to pick from the set the other {@code by...} fields select in each period; {@code -1} is the last. */
    public List<Integer> getBySetPos() { return bySetPos; }
    /** First day of the week, {@code "MO"} ... {@code "SU"}; {@code null} is {@code "MO"}. */
    public String getWeekStart() { return weekStart; }

    public static Builder builder() { return new Builder(); }

    public static final class Builder {
        private String frequency;
        private Integer interval;
        private Integer count;
        private String until;
        private List<String> byDay;
        private List<Integer> byMonthDay;
        private List<Integer> byMonth;
        private List<Integer> bySetPos;
        private String weekStart;

        public Builder frequency(String v)        { this.frequency = v; return this; }
        public Builder interval(Integer v)        { this.interval = v; return this; }
        public Builder count(Integer v)           { this.count = v; return this; }
        public Builder until(String v)            { this.until = v; return this; }
        public Builder byDay(List<String> v)      { this.byDay = v; return this; }
        public Builder byMonthDay(List<Integer> v){ this.byMonthDay = v; return this; }
        public Builder byMonth(List<Integer> v)   { this.byMonth = v; return this; }
        public Builder bySetPos(List<Integer> v)  { this.bySetPos = v; return this; }
        public Builder weekStart(String v)        { this.weekStart = v; return this; }

        public RecurrenceRule build() { return new RecurrenceRule(this); }
    }
}
