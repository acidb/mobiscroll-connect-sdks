using System;
using System.Net;
using System.Text.Json;
using System.Threading.Tasks;
using Mobiscroll.Connect.Models;
using Mobiscroll.Connect.Tests.TestHelpers;

namespace Mobiscroll.Connect.Tests;

/// <summary>
/// BUG-62: Title, Start and End are not nullable on the model, so an update that does not set them used to send an
/// empty title and the year 1 and overwrite the event. They are now left out of the body while they hold their defaults.
/// </summary>
public class EventUpdateDefaultsTests
{
    private const string Ok = """{"provider":"caldav","id":"e","calendarId":"c","title":"x","start":"2027-04-06T09:00:00Z","end":"2027-04-06T10:00:00Z","allDay":false}""";

    private static async Task<JsonElement> Send(EventUpdateData data)
    {
        var handler = new FakeHttpMessageHandler().Enqueue(HttpStatusCode.OK, Ok);
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at" });
        await client.Events.UpdateAsync(data);
        return JsonDocument.Parse(handler.Requests[0].Body!).RootElement.Clone();
    }

    private static EventUpdateData Ids() => new() { Provider = Provider.CalDav, CalendarId = "c", EventId = "e" };

    [Fact]
    public async Task UpdateWithoutTitleStartEnd_LeavesThemOut()
    {
        var data = Ids();
        data.Description = "only this changes";

        var root = await Send(data);

        Assert.False(root.TryGetProperty("title", out _));
        Assert.False(root.TryGetProperty("start", out _));
        Assert.False(root.TryGetProperty("end", out _));
        Assert.Equal("only this changes", root.GetProperty("description").GetString());
    }

    [Fact]
    public async Task UpdateWithTitleStartEnd_StillSendsThem()
    {
        var data = Ids();
        data.Title = "T";
        data.Start = new DateTime(2027, 4, 6, 9, 0, 0, DateTimeKind.Utc);
        data.End = new DateTime(2027, 4, 6, 10, 0, 0, DateTimeKind.Utc);

        var root = await Send(data);

        Assert.Equal("T", root.GetProperty("title").GetString());
        Assert.Equal("2027-04-06T09:00:00Z", root.GetProperty("start").GetString());
        Assert.Equal("2027-04-06T10:00:00Z", root.GetProperty("end").GetString());
    }

    [Fact]
    public async Task EachOfTheThree_IsDecidedOnItsOwn()
    {
        var data = Ids();
        data.Start = new DateTime(2027, 4, 6, 9, 0, 0, DateTimeKind.Utc);

        var root = await Send(data);

        Assert.False(root.TryGetProperty("title", out _));
        Assert.Equal("2027-04-06T09:00:00Z", root.GetProperty("start").GetString());
        Assert.False(root.TryGetProperty("end", out _));
    }

    [Fact]
    public async Task ClearTitle_StillSendsNullForTheTitle_WhenTheTitleIsEmpty()
    {
        var data = Ids();
        data.Clear.Add(EventField.Title);

        var root = await Send(data);

        Assert.Equal(JsonValueKind.Null, root.GetProperty("title").ValueKind);
        Assert.False(root.TryGetProperty("start", out _));
    }
}
