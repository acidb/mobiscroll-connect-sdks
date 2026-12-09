using System.Collections.Generic;
using System.Text.Json.Serialization;

namespace Mobiscroll.Connect.Models;

/// <summary>
/// A recurrence rule to write, as the <c>Recurrence</c> of <see cref="EventCreateData"/> and
/// <see cref="EventUpdateData"/>. Every field means what the same part of an RFC 5545 <c>RRULE</c> means, on
/// every provider; a rule a provider cannot store exactly is rejected with a
/// <see cref="Exceptions.ValidationException"/> whose <see cref="Exceptions.ValidationException.Reason"/> is
/// <c>"recurrence_unsupported"</c>.
/// <para>
/// <see cref="Count"/> (the number of occurrences) and <see cref="Until"/> (the last possible date-time,
/// <c>"YYYYMMDDTHHMMSSZ"</c> in UTC, or a date, <c>"YYYYMMDD"</c>) cannot be combined. In a <c>"MONTHLY"</c> or
/// <c>"YEARLY"</c> rule a <see cref="ByDay"/> code can carry an ordinal, for example <c>"2TU"</c> or <c>"-1FR"</c>.
/// <see cref="BySetPos"/> and <see cref="WeekStart"/> are available from version 1.8.0.
/// </para>
/// </summary>
public sealed class RecurrenceRule
{
    /// <summary>"DAILY" | "WEEKLY" | "MONTHLY" | "YEARLY"</summary>
    public string Frequency { get; set; } = "DAILY";

    public int? Interval { get; set; }
    public int? Count { get; set; }
    public string? Until { get; set; }

    /// <summary>Weekday codes (<c>"MO"</c> ... <c>"SU"</c>); in a monthly or yearly rule a code can carry an ordinal, such as <c>"2TU"</c> or <c>"-1FR"</c>.</summary>
    public List<string>? ByDay { get; set; }

    public List<int>? ByMonthDay { get; set; }
    public List<int>? ByMonth { get; set; }

    /// <summary>
    /// Positions to pick from the set the other <c>By...</c> fields select in each period; <c>-1</c> is the last,
    /// for example <c>new List&lt;int&gt; { -1 }</c> with weekdays in <see cref="ByDay"/> for the last weekday of the month.
    /// </summary>
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public List<int>? BySetPos { get; set; }

    /// <summary>First day of the week, <c>"MO"</c> ... <c>"SU"</c>; <c>null</c> is <c>"MO"</c>.</summary>
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? WeekStart { get; set; }
}
