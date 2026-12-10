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
}
