using System;
using System.Globalization;
using System.Text.Json;
using System.Threading;
using System.Threading.Tasks;
using Mobiscroll.Connect.Internal;
using Mobiscroll.Connect.Models;

namespace Mobiscroll.Connect.Resources;

public sealed class Events
{
    private readonly ApiClient _client;

    internal Events(ApiClient client)
    {
        _client = client;
    }

    /// <summary>
    /// List events matching the given filters. <see cref="EventListParams.EventIds"/> returns only the given
    /// events; <see cref="EventsListResponse.Info"/> carries the providers that failed and the calendars no
    /// connected account can read.
    /// <para>
    /// A series master (with <see cref="EventListParams.SingleEvents"/> <c>= false</c>) has
    /// <see cref="CalendarEvent.Recurrence"/>: the rule of the series, the occurrences that were deleted or changed,
    /// and whether the rule could be described in full. Occurrences and single events have none.
    /// </para>
    /// </summary>
    public async Task<EventsListResponse> ListAsync(EventListParams? listParams = null, CancellationToken ct = default)
    {
        var path = "/events";
        if (listParams is not null)
        {
            var qs = new QueryStringBuilder()
                .Add("pageSize", listParams.PageSize)
                .Add("start", FormatDate(listParams.Start))
                .Add("end", FormatDate(listParams.End))
                .Add("nextPageToken", listParams.NextPageToken)
                .Add("singleEvents", listParams.SingleEvents)
                .Add("includeCancelled", listParams.IncludeCancelled);

            if (listParams.CalendarIds is { Count: > 0 })
            {
                qs.Add("calendarIds", JsonSerializer.Serialize(listParams.CalendarIds, ApiClient.JsonOptions));
            }

            if (listParams.EventIds is not null)
            {
                qs.Add("eventIds", JsonSerializer.Serialize(listParams.EventIds, ApiClient.JsonOptions));
            }

            if (!qs.IsEmpty)
            {
                path = $"/events?{qs}";
            }
        }

        var result = await _client.GetAsync<EventsListResponse>(path, ct).ConfigureAwait(false);
        return result ?? new EventsListResponse();
    }

    /// <summary>
    /// Create a new event on the given provider+calendar.
    /// <para>
    /// Set <see cref="EventCreateData.Recurrence"/> to create a recurring series; the returned event is its master,
    /// with <see cref="CalendarEvent.Recurrence"/> set. A rule that breaks RFC 5545, or that the calendar provider
    /// cannot store exactly, throws a <see cref="Exceptions.ValidationException"/> whose
    /// <see cref="Exceptions.ValidationException.Reason"/> is <c>"recurrence_invalid"</c> or <c>"recurrence_unsupported"</c>.
    /// </para>
    /// </summary>
    public async Task<CalendarEvent> CreateAsync(EventCreateData data, CancellationToken ct = default)
    {
        if (data is null)
        {
            throw new ArgumentNullException(nameof(data));
        }
        var result = await _client.PostJsonAsync<CalendarEvent>("/event", data, ct).ConfigureAwait(false);
        return result ?? throw new InvalidOperationException("Event creation returned no body");
    }

    /// <summary>
    /// Update an existing event.
    /// <para>
    /// For an occurrence of a recurring series, set <see cref="EventUpdateData.RecurringEventId"/> and
    /// <see cref="EventUpdateData.UpdateMode"/>. <c>"following"</c> splits the series at the occurrence, and the
    /// returned event is the new series, with a new ID.
    /// </para>
    /// <para>
    /// A field that is left unset keeps its value. <see cref="EventCreateData.Title"/>, <see cref="EventCreateData.Start"/>
    /// and <see cref="EventCreateData.End"/> are not nullable, so they are left out of the request while they are empty
    /// or <c>default</c>, and the event keeps them (SDK 1.8.0; 1.7.x sent an empty title and the year 1). To remove a
    /// value, add the field to <see cref="EventUpdateData.Clear"/>.
    /// </para>
    /// <para>
    /// <see cref="EventCreateData.Recurrence"/> replaces the whole rule of a series, and <c>null</c> keeps the rule. An
    /// update cannot turn a series into a single event: delete the series and create the event again. A rule the API
    /// rejects throws a
    /// <see cref="Exceptions.ValidationException"/> whose <see cref="Exceptions.ValidationException.Reason"/> is
    /// <c>"recurrence_invalid"</c> or <c>"recurrence_unsupported"</c>.
    /// </para>
    /// </summary>
    /// <exception cref="Exceptions.ValidationException">The API rejects the request (HTTP 400/422).</exception>
    public async Task<CalendarEvent> UpdateAsync(EventUpdateData data, CancellationToken ct = default)
    {
        if (data is null)
        {
            throw new ArgumentNullException(nameof(data));
        }
        // Title, Start and End are not nullable on the model (EventUpdateData inherits them from EventCreateData), so an
        // update that does not set them would send an empty title and the year 1 and overwrite the event. They are left
        // out of the body while they hold their defaults; Clear writes each removed field as null in the same body.
        var node = JsonSerializer.SerializeToNode(data, ApiClient.JsonOptions)!.AsObject();
        if (string.IsNullOrEmpty(data.Title))
        {
            node.Remove("title");
        }
        if (data.Start == default)
        {
            node.Remove("start");
        }
        if (data.End == default)
        {
            node.Remove("end");
        }
        foreach (var field in data.Clear)
        {
            if (!Enum.IsDefined(typeof(EventField), field))
            {
                throw new ArgumentException($"{field} is not a field that an update can remove.", nameof(data));
            }
            node[JsonNamingPolicy.CamelCase.ConvertName(field.ToString())] = null;
        }
        object body = node;
        var result = await _client.PutJsonAsync<CalendarEvent>("/event", body, ct).ConfigureAwait(false);
        return result ?? throw new InvalidOperationException("Event update returned no body");
    }

    /// <summary>Delete an event (optionally a single recurrence instance).</summary>
    public Task DeleteAsync(EventDeleteParams deleteParams, CancellationToken ct = default)
    {
        if (deleteParams is null)
        {
            throw new ArgumentNullException(nameof(deleteParams));
        }

        var qs = new QueryStringBuilder()
            .Add("provider", deleteParams.Provider.ToWireString())
            .Add("calendarId", deleteParams.CalendarId)
            .Add("eventId", deleteParams.EventId)
            .Add("recurringEventId", deleteParams.RecurringEventId)
            .Add("deleteMode", deleteParams.DeleteMode);

        var path = qs.IsEmpty ? "/event" : $"/event?{qs}";
        return _client.DeleteAsync(path, ct);
    }

    private static string? FormatDate(DateTime? value)
    {
        if (!value.HasValue) return null;
        var dt = value.Value;
        var utc = dt.Kind == DateTimeKind.Utc ? dt : dt.ToUniversalTime();
        return utc.ToString("yyyy-MM-ddTHH:mm:ss.fffZ", CultureInfo.InvariantCulture);
    }
}
