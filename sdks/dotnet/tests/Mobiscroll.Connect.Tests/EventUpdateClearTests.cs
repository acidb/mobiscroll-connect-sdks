using System;
using System.Linq;
using System.Net;
using System.Text.Json;
using System.Threading.Tasks;
using Mobiscroll.Connect.Models;
using Mobiscroll.Connect.Tests.TestHelpers;

namespace Mobiscroll.Connect.Tests;

/// <summary>IMP-13: <see cref="EventUpdateData.Clear"/> sends null for the named fields and changes nothing else.</summary>
public class EventUpdateClearTests
{
    private const string Ok = """{"provider":"caldav","id":"e","calendarId":"c","title":"x","start":"2027-04-06T09:00:00Z","end":"2027-04-06T10:00:00Z","allDay":false}""";

    private static async Task<string> Send(EventUpdateData data)
    {
        var handler = new FakeHttpMessageHandler().Enqueue(HttpStatusCode.OK, Ok);
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at" });
        await client.Events.UpdateAsync(data);
        return handler.Requests[0].Body!;
    }

    private static EventUpdateData Base() => new()
    {
        Provider = Provider.CalDav, CalendarId = "c", EventId = "e",
        Title = "T",
        Start = new DateTime(2027, 4, 6, 9, 0, 0, DateTimeKind.Utc),
        End = new DateTime(2027, 4, 6, 10, 0, 0, DateTimeKind.Utc),
    };

    [Fact]
    public async Task Clear_WritesEveryNamedFieldAsNull_AndLeavesTheOthersAlone()
    {
        var data = Base();
        data.Description = "set and cleared";
        data.Location = "kept";
        foreach (var field in Enum.GetValues<EventField>()) data.Clear.Add(field);

        var root = JsonDocument.Parse(await Send(data)).RootElement;

        foreach (var name in new[] { "title", "description", "location", "attendees", "custom", "availability", "privacy", "status", "conference" })
        {
            Assert.Equal(JsonValueKind.Null, root.GetProperty(name).ValueKind);
        }
        Assert.Equal("e", root.GetProperty("eventId").GetString());
        Assert.Equal("c", root.GetProperty("calendarId").GetString());
        // Each key once: a field that was set and cleared is not written twice.
        Assert.Equal(root.EnumerateObject().Count(), root.EnumerateObject().Select(p => p.Name).Distinct().Count());
    }

    [Fact]
    public async Task Clear_OnlyTheNamedFieldsBecomeNull()
    {
        var data = Base();
        data.Description = "kept";
        data.Clear.Add(EventField.Location);

        var root = JsonDocument.Parse(await Send(data)).RootElement;

        Assert.Equal("kept", root.GetProperty("description").GetString());
        Assert.Equal("T", root.GetProperty("title").GetString());
        Assert.Equal(JsonValueKind.Null, root.GetProperty("location").ValueKind);
        Assert.False(root.TryGetProperty("custom", out _));
        Assert.False(root.TryGetProperty("conference", out _));
    }

    [Fact]
    public async Task NoClear_SendsTheSameBodyAsBefore()
    {
        var body = await Send(Base());
        Assert.Equal(
            """{"eventId":"e","provider":"caldav","calendarId":"c","title":"T","start":"2027-04-06T09:00:00Z","end":"2027-04-06T10:00:00Z"}""",
            body);
    }

    [Fact]
    public void Clear_IsNotPartOfTheObjectsOwnJson()
    {
        var data = Base();
        data.Clear.Add(EventField.Title);
        Assert.DoesNotContain("Clear", JsonSerializer.Serialize(data));
    }

    [Fact]
    public async Task Clear_AnUnknownFieldThrowsBeforeAnythingIsSent()
    {
        var handler = new FakeHttpMessageHandler().Enqueue(HttpStatusCode.OK, Ok);
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at" });
        var data = Base();
        data.Clear.Add((EventField)99);

        await Assert.ThrowsAsync<ArgumentException>(() => client.Events.UpdateAsync(data));
        Assert.Empty(handler.Requests);
    }
}
