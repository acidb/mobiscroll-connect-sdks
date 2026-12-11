using System.Collections.Generic;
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
    /// The fields the update removes. Each is sent as <c>null</c>, which removes the value of the field, and a field that
    /// is also set is still removed: <c>Clear = { EventField.Description, EventField.Conference }</c>. A field that is
    /// left unset is not removed here; it is left out of the request, and the API keeps its value. It is not part of the
    /// JSON of the object itself: <see cref="Resources.Events.UpdateAsync"/> adds the <c>null</c> entries to the request.
    /// </summary>
    [JsonIgnore]
    public IList<EventField> Clear { get; } = new List<EventField>();
}
