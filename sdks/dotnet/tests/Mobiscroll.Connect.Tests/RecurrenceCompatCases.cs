using System;
using System.Collections.Generic;
using System.Text.Json;
using Mobiscroll.Connect.Models;

namespace Mobiscroll.Connect.Tests;

/// <summary>
/// 1.7.x inputs for the golden JSON of <see cref="RecurrenceCompatTests"/>. This file uses only identifiers that
/// exist in .NET SDK 1.7.x, so it compiles and passes on the previous release too.
/// </summary>
internal static class RecurrenceCompatCases
{
    private static readonly DateTime Start = new(2027, 3, 9, 10, 0, 0, DateTimeKind.Utc);

    public static RecurrenceRule FullRule() => new()
    {
        Frequency = "MONTHLY",
        Interval = 2,
        Count = 5,
        Until = "20271231T000000Z",
        ByDay = new List<string> { "2TU", "-1FR" },
        ByMonthDay = new List<int> { 1, 2 },
        ByMonth = new List<int> { 3 },
    };

    public static EventUpdateData UpdateFull() => new()
    {
        Provider = Provider.Google,
        CalendarId = "c1",
        EventId = "occ",
        RecurringEventId = "ser",
        UpdateMode = "following",
        Title = "T <&>",
        Description = "D",
        Location = "L",
        Start = Start,
        End = Start.AddHours(1),
        AllDay = false,
        Attendees = new List<string> { "a@x.com" },
        Recurrence = FullRule(),
        Custom = new Dictionary<string, object> { ["k"] = "v" },
        Availability = "busy",
        Privacy = "private",
        Status = "confirmed",
        Conference = "https://m.example/x",
        ConferenceData = new EventConferenceData { AutoGenerate = true, Provider = "google" },
    };

    public static EventUpdateData UpdateMin() => new() { Provider = Provider.Google, CalendarId = "c", EventId = "e" };

    public static EventUpdateData UpdateWithRule() => new()
    {
        Provider = Provider.Google,
        CalendarId = "c",
        EventId = "e",
        Recurrence = new RecurrenceRule { Frequency = "WEEKLY", ByDay = new List<string> { "MO" } },
    };

    public static EventCreateData CreateFull() => new()
    {
        Provider = Provider.Google,
        CalendarId = "c1",
        Title = "T",
        Start = Start,
        End = Start.AddHours(1),
        Description = "D",
        Location = "L",
        AllDay = false,
        Attendees = new List<string> { "a@x.com" },
        Recurrence = FullRule(),
        Custom = new Dictionary<string, object> { ["k"] = "v" },
        Conference = "https://m.example/x",
        ConferenceData = new EventConferenceData { AutoGenerate = true, Provider = "google" },
        Availability = "busy",
        Privacy = "private",
        Status = "confirmed",
    };

    public static EventCreateData CreateMin() => new()
    {
        Provider = Provider.Google,
        CalendarId = "c1",
        Title = "T",
        Start = Start,
        End = Start.AddHours(1),
    };

    private const string EventJson = """
        {"provider":"google","id":"e1","calendarId":"c1","title":"Review","description":"D",
         "start":"2027-03-09T10:00:00.000Z","end":"2027-03-09T11:00:00.000Z","allDay":false,
         "recurringEventId":"ser","color":"#fff","location":"L",
         "attendees":[{"email":"a@x.com","status":"accepted","organizer":true}],
         "custom":{"k":"v"},"conference":"https://m.example/x","conferenceData":{"provider":"google-meet"},
         "availability":"busy","privacy":"private","status":"confirmed","lastModified":"2027-03-01T00:00:00.000Z",
         "link":"https://l.example/e1","original":{"id":"e1"}}
        """;

    public static CalendarEvent EventFull() => JsonSerializer.Deserialize<CalendarEvent>(EventJson, ApiClient.JsonOptions)!;

    public static CalendarEvent EventMin() => new();

    public static WebhookEvent WebhookEventFull()
        => JsonSerializer.Deserialize<WebhookEvent>(EventJson.Replace("\"provider\":\"google\",\"id\":\"e1\"", "\"provider\":\"google\",\"id\":\"e1\",\"changeType\":\"updated\""), ApiClient.JsonOptions)!;

    /// <summary>Every case, serialized with the SDK's options and with default options, as a caller might.</summary>
    public static IReadOnlyDictionary<string, Func<string>> All()
    {
        var cases = new Dictionary<string, Func<string>>();
        void Add(string name, Func<object> make)
        {
            cases[name + "/sdk"] = () => JsonSerializer.Serialize(make(), ApiClient.JsonOptions);
            cases[name + "/plain"] = () => JsonSerializer.Serialize(make(), new JsonSerializerOptions());
        }

        Add("updateFull", () => UpdateFull());
        Add("updateMin", () => UpdateMin());
        Add("updateEmpty", () => new EventUpdateData());
        Add("updateWithRule", () => UpdateWithRule());
        Add("createFull", () => CreateFull());
        Add("createMin", () => CreateMin());
        Add("ruleFull", () => FullRule());
        Add("ruleDefault", () => new RecurrenceRule());
        Add("eventFull", () => EventFull());
        Add("eventMin", () => EventMin());
        Add("webhookEventFull", () => WebhookEventFull());
        return cases;
    }
}
