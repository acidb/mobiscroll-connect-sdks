using System.Text.Json.Serialization;

namespace Mobiscroll.Connect.Models;

public sealed class EventUpdateData : EventCreateData
{
    public string EventId { get; set; } = string.Empty;
    public string? RecurringEventId { get; set; }

    /// <summary>
    /// "this" | "following" | "all". <c>"following"</c> on an occurrence (with <see cref="RecurringEventId"/>) splits the
    /// series at that occurrence, and <see cref="Resources.Events.UpdateAsync"/> returns the new series, with a new ID.
    /// </summary>
    public string? UpdateMode { get; set; }

    /// <summary>
    /// <c>true</c> removes the recurrence rule of a series, so it becomes a single event: the request body then has
    /// <c>"recurrence":null</c>. Not a JSON field of its own. <see cref="EventCreateData.Recurrence"/> replaces the
    /// whole rule and <c>null</c> keeps it; combining it with <see cref="RemoveRecurrence"/> <c>= true</c> makes
    /// <see cref="Resources.Events.UpdateAsync"/> throw a <see cref="Exceptions.ValidationException"/> before any
    /// request is sent. Available from version 1.8.0.
    /// </summary>
    [JsonIgnore]
    public bool RemoveRecurrence { get; set; }
}
