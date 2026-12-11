using System.Net;
using System.Text.Json;
using Mobiscroll.Connect.Exceptions;
using Mobiscroll.Connect.Models;
using Mobiscroll.Connect.Tests.TestHelpers;

namespace Mobiscroll.Connect.Tests;

/// <summary>
/// 1.7.x behaviour that must not change in 1.8.0. Uses only identifiers that exist in .NET SDK 1.7.x, so these
/// tests pass on the previous release too; the golden strings are its output.
/// </summary>
public class RecurrenceCompatTests
{
    public static IEnumerable<object[]> Names() => RecurrenceCompatCases.All().Keys.Select(k => new object[] { k });

    [Fact]
    public void Golden_CoversEveryCase()
        => Assert.Equal(RecurrenceCompatGolden.Json.Keys.OrderBy(k => k), RecurrenceCompatCases.All().Keys.OrderBy(k => k));

    [Theory]
    [MemberData(nameof(Names))]
    public void Serialization_OfA17xInput_IsByteForByteTheSame(string name)
        => Assert.Equal(RecurrenceCompatGolden.Json[name], RecurrenceCompatCases.All()[name]());

    [Fact]
    public async Task UpdateAsync_WithA17xInput_SendsTheGoldenBody()
    {
        var handler = new FakeHttpMessageHandler()
            .Enqueue(HttpStatusCode.OK, """{"id":"e","provider":"google","calendarId":"c"}""")
            .Enqueue(HttpStatusCode.OK, """{"id":"e","provider":"google","calendarId":"c"}""")
            .Enqueue(HttpStatusCode.OK, """{"id":"e","provider":"google","calendarId":"c"}""");
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at" });

        await client.Events.UpdateAsync(RecurrenceCompatCases.UpdateFull());
        await client.Events.UpdateAsync(RecurrenceCompatCases.UpdateMin());
        await client.Events.UpdateAsync(RecurrenceCompatCases.UpdateWithRule());

        Assert.Equal(RecurrenceCompatGolden.Json["updateFull/sdk"], handler.Requests[0].Body);
        // BUG-62 (1.8.0): an update that leaves Title, Start and End at their defaults no longer sends an empty title
        // and the year 1; the rest of the 1.7.x body is unchanged.
        Assert.Equal("""{"eventId":"e","provider":"google","calendarId":"c"}""", handler.Requests[1].Body);
        Assert.Equal("""{"eventId":"e","provider":"google","calendarId":"c","recurrence":{"frequency":"WEEKLY","byDay":["MO"]}}""", handler.Requests[2].Body);
    }

    [Fact]
    public async Task CreateAsync_WithA17xInput_SendsTheGoldenBody()
    {
        var handler = new FakeHttpMessageHandler()
            .Enqueue(HttpStatusCode.OK, """{"id":"e","provider":"google","calendarId":"c"}""")
            .Enqueue(HttpStatusCode.OK, """{"id":"e","provider":"google","calendarId":"c"}""");
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at" });

        await client.Events.CreateAsync(RecurrenceCompatCases.CreateFull());
        await client.Events.CreateAsync(RecurrenceCompatCases.CreateMin());

        Assert.Equal(RecurrenceCompatGolden.Json["createFull/sdk"], handler.Requests[0].Body);
        Assert.Equal(RecurrenceCompatGolden.Json["createMin/sdk"], handler.Requests[1].Body);
    }

    [Fact]
    public async Task UpdateAsync_WithA17xInput_ResendsTheGoldenBodyAfterATokenRefresh()
    {
        var handler = new FakeHttpMessageHandler()
            .Enqueue(HttpStatusCode.Unauthorized, """{"message":"expired"}""")
            .Enqueue(HttpStatusCode.OK, """{"access_token":"at2","token_type":"Bearer","expires_in":3600}""")
            .Enqueue(HttpStatusCode.OK, """{"id":"e","provider":"google","calendarId":"c"}""");
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at", RefreshToken = "rt" });

        await client.Events.UpdateAsync(RecurrenceCompatCases.UpdateFull());

        Assert.Equal(3, handler.Requests.Count);
        Assert.Equal(RecurrenceCompatGolden.Json["updateFull/sdk"], handler.Requests[0].Body);
        Assert.Equal(RecurrenceCompatGolden.Json["updateFull/sdk"], handler.Requests[2].Body);
    }

    [Fact]
    public void RecurrenceRule_KeepsItsDefaults()
    {
        var rule = new RecurrenceRule();
        Assert.Equal("DAILY", rule.Frequency);
        Assert.Null(rule.Interval);
        Assert.Null(rule.Count);
        Assert.Null(rule.Until);
        Assert.Null(rule.ByDay);
        Assert.Null(rule.ByMonthDay);
        Assert.Null(rule.ByMonth);
    }

    [Fact]
    public void ValidationException_KeepsItsOneAndTwoArgumentConstructors()
    {
        var plain = new ValidationException("m");
        Assert.Equal("m", plain.Message);
        Assert.Equal("VALIDATION_ERROR", plain.CodeString);
        Assert.Null(plain.Details);

        using var doc = JsonDocument.Parse("""{"field":"x"}""");
        var withDetails = new ValidationException("m", doc.RootElement.Clone());
        Assert.Equal("x", withDetails.Details!.Value.GetProperty("field").GetString());
        Assert.Equal("VALIDATION_ERROR", withDetails.CodeString);
    }

    [Fact]
    public async Task ValidationError_KeepsItsMessageAndCodeString()
    {
        var handler = new FakeHttpMessageHandler()
            .Enqueue(HttpStatusCode.BadRequest, """{"message":"bad","code":"recurrence_invalid","details":{"a":1}}""");
        using var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at" });

        var ex = await Assert.ThrowsAsync<ValidationException>(() => client.Events.UpdateAsync(RecurrenceCompatCases.UpdateMin()));

        Assert.Equal("bad", ex.Message);
        Assert.Equal("VALIDATION_ERROR", ex.CodeString);
        Assert.Equal(1, ex.Details!.Value.GetProperty("a").GetInt32());
    }

    [Fact]
    public void ACalendarEventWithoutARecurrence_SerializesWithoutTheKeyUnderAnyOptions()
    {
        foreach (var options in new[] { ApiClient.JsonOptions, new JsonSerializerOptions() })
        {
            Assert.DoesNotContain("ecurrence\":", JsonSerializer.Serialize(RecurrenceCompatCases.EventFull(), options).Replace("ecurringEventId\":", ""));
            Assert.DoesNotContain("ecurrence\":", JsonSerializer.Serialize(RecurrenceCompatCases.WebhookEventFull(), options).Replace("ecurringEventId\":", ""));
        }
    }
}
