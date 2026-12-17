using System.Collections.Generic;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Mobiscroll.Connect.Models;

/// <summary>
/// The rule of a recurring series as the API returns it, in <see cref="CalendarEvent.Recurrence"/> of a series
/// master. Occurrences and single events have none (<c>null</c>); an occurrence's
/// <see cref="CalendarEvent.RecurringEventId"/> names its series.
/// <para>
/// <see cref="Frequency"/> is <c>null</c> for a rule that repeats more often than daily (made outside Connect);
/// <see cref="Lossy"/> is then <c>true</c>. <see cref="Exceptions"/> holds the original start of every deleted or
/// changed occurrence of the whole series, <c>"YYYYMMDDTHHMMSSZ"</c> in UTC (UTC midnight for an all-day
/// series), kept as the strings the API sends and not parsed; it is empty when there are none.
/// <see cref="Lossy"/> is <c>true</c> when the provider's rule has a part no field describes (the full rule is in
/// <see cref="CalendarEvent.Original"/>), or when <see cref="Exceptions"/> may be incomplete because the series
/// could not be read. Updating with the <see cref="ToRule"/> of a lossy recurrence is rejected with a
/// <see cref="Mobiscroll.Connect.Exceptions.ValidationException"/>. Fields the API adds later are ignored.
/// </para>
/// Available from version 1.8.0.
/// </summary>
public sealed class EventRecurrence
{
    private List<string> _exceptions = new();

    /// <summary>"DAILY" | "WEEKLY" | "MONTHLY" | "YEARLY"; <c>null</c> for a rule that repeats more often than daily.</summary>
    public string? Frequency { get; set; }

    public int? Interval { get; set; }
    public int? Count { get; set; }

    /// <summary>The last possible date-time, <c>"YYYYMMDDTHHMMSSZ"</c> in UTC, or a date, <c>"YYYYMMDD"</c>.</summary>
    public string? Until { get; set; }

    /// <summary>Weekday codes, with an ordinal in a monthly or yearly rule, such as <c>"2TU"</c> or <c>"-1FR"</c>.</summary>
    public List<string>? ByDay { get; set; }

    public List<int>? ByMonthDay { get; set; }
    public List<int>? ByMonth { get; set; }

    /// <summary>Positions picked from the set the other <c>By...</c> fields select in each period; <c>-1</c> is the last.</summary>
    public List<int>? BySetPos { get; set; }

    /// <summary>First day of the week, <c>"MO"</c> ... <c>"SU"</c>.</summary>
    public string? WeekStart { get; set; }

    /// <summary>
    /// The original start of every deleted or changed occurrence of the series, as <c>"YYYYMMDDTHHMMSSZ"</c>
    /// strings in UTC; empty when there are none, never <c>null</c>. Read-only information: <see cref="ToRule"/> leaves it out.
    /// </summary>
    public List<string> Exceptions
    {
        get => _exceptions;
        set => _exceptions = value ?? new();
    }

    /// <summary>
    /// <c>true</c> when the rule has a part no field describes, or <see cref="Exceptions"/> may be incomplete.
    /// <c>false</c> when the API does not send it.
    /// </summary>
    [JsonConverter(typeof(LenientBooleanConverter))]
    public bool Lossy { get; set; }

    /// <summary>
    /// The rule part of this recurrence (without <see cref="Exceptions"/> and <see cref="Lossy"/>) as a
    /// <see cref="RecurrenceRule"/>, so a returned recurrence can be sent back as the <c>Recurrence</c> of an
    /// <see cref="EventUpdateData"/>: the same rule leaves the series and its exceptions untouched. The result
    /// shares no lists with this recurrence. When <see cref="Frequency"/> is <c>null</c> the rule's
    /// <see cref="RecurrenceRule.Frequency"/> is <c>null</c> too, so it is left out of a request and the API rejects it.
    /// </summary>
    public RecurrenceRule ToRule() => new()
    {
        Frequency = Frequency!,
        Interval = Interval,
        Count = Count,
        Until = Until,
        ByDay = ByDay is null ? null : new List<string>(ByDay),
        ByMonthDay = ByMonthDay is null ? null : new List<int>(ByMonthDay),
        ByMonth = ByMonth is null ? null : new List<int>(ByMonth),
        BySetPos = BySetPos is null ? null : new List<int>(BySetPos),
        WeekStart = WeekStart,
    };

    /// <summary>Reads <c>null</c> as <c>false</c>, so one empty value does not fail a whole response.</summary>
    private sealed class LenientBooleanConverter : JsonConverter<bool>
    {
        public override bool HandleNull => true;

        public override bool Read(ref Utf8JsonReader reader, System.Type typeToConvert, JsonSerializerOptions options)
            => reader.TokenType != JsonTokenType.Null && reader.GetBoolean();

        public override void Write(Utf8JsonWriter writer, bool value, JsonSerializerOptions options)
            => writer.WriteBooleanValue(value);
    }
}
