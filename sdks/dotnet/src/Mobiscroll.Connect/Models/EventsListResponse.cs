using System.Collections.Generic;

namespace Mobiscroll.Connect.Models;

public sealed class EventsListResponse
{
    public List<CalendarEvent> Events { get; set; } = new();
    public int? PageSize { get; set; }
    public string? NextPageToken { get; set; }

    /// <summary>
    /// One message per provider queried for the page, keyed by provider wire string (e.g. <c>"google"</c>):
    /// whether it returned events, or its error. With <see cref="EventListParams.EventIds"/>, a calendar no
    /// connected account can read is its provider's error (that calendar's IDs are then left out of
    /// <see cref="Events"/>). Connect sends it in every response from 1.8.0 on; <c>null</c> when absent
    /// (an older server).
    /// </summary>
    public Dictionary<string, string>? Info { get; set; }
}
