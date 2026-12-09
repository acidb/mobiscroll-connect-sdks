using System.Net;
using System.Text.Json;
using Mobiscroll.Connect.Exceptions;
using Mobiscroll.Connect.Models;
using Mobiscroll.Connect.Tests.TestHelpers;

namespace Mobiscroll.Connect.Tests;

/// <summary>Recurrence in .NET SDK 1.8.0: rules to write, <see cref="EventRecurrence"/> to read, removing a rule, the error reason.</summary>
public class RecurrenceTests
{
    private const string SeriesMaster = """
        {"id":"series123","provider":"google","calendarId":"primary","title":"Review",
         "start":"2027-03-09T10:00:00.000Z","end":"2027-03-09T11:00:00.000Z",
         "recurrence":{"frequency":"MONTHLY","interval":1,"byDay":["MO","TU","WE","TH","FR"],
                       "bySetPos":[-1],"weekStart":"MO","exceptions":["20270427T080000Z","20270528T080000Z"],"lossy":true}}
        """;

    private static readonly DateTime Start = new(2027, 3, 9, 10, 0, 0, DateTimeKind.Utc);

    private static (MobiscrollConnectClient Client, FakeHttpMessageHandler Handler) Setup(params (HttpStatusCode Status, string Body)[] responses)
    {
        var handler = new FakeHttpMessageHandler();
        foreach (var (status, body) in responses) handler.Enqueue(status, body);
        var client = ClientFactory.Create(handler);
        client.SetCredentials(new TokenResponse { AccessToken = "at", RefreshToken = "rt" });
        return (client, handler);
    }

    // ---- the rule to write ---------------------------------------------------------------------

    [Fact]
    public async Task CreateAsync_SendsWeekStartBySetPosAndOrdinalByDay()
    {
        var (client, handler) = Setup((HttpStatusCode.OK, SeriesMaster), (HttpStatusCode.OK, SeriesMaster));
        using var _ = client;

        var created = await client.Events.CreateAsync(new EventCreateData
        {
            Provider = Provider.Google,
            CalendarId = "primary",
            Title = "Review",
            Start = Start,
            End = Start.AddHours(1),
            Recurrence = new RecurrenceRule
            {
                Frequency = "MONTHLY",
                ByDay = new() { "MO", "TU", "WE", "TH", "FR" },
                BySetPos = new() { -1 },
                WeekStart = "SU",
            },
        });
        await client.Events.CreateAsync(new EventCreateData
        {
            Provider = Provider.Google,
            CalendarId = "primary",
            Title = "Pay day",
            Start = Start,
            End = Start.AddHours(1),
            Recurrence = new RecurrenceRule { Frequency = "MONTHLY", ByDay = new() { "2TU", "-1FR" } },
        });

        Assert.Equal(
            """{"provider":"google","calendarId":"primary","title":"Review","start":"2027-03-09T10:00:00Z","end":"2027-03-09T11:00:00Z","recurrence":{"frequency":"MONTHLY","byDay":["MO","TU","WE","TH","FR"],"bySetPos":[-1],"weekStart":"SU"}}""",
            handler.Requests[0].Body);
        Assert.Contains("\"byDay\":[\"2TU\",\"-1FR\"]", handler.Requests[1].Body);
        Assert.NotNull(created.Recurrence);
        Assert.Equal(2, created.Recurrence!.Exceptions.Count);
    }

    [Fact]
    public async Task UpdateAsync_ReplacesTheRuleWhenRecurrenceIsSet()
    {
        var (client, handler) = Setup((HttpStatusCode.OK, SeriesMaster));
        using var _ = client;

        await client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = Provider.Google,
            CalendarId = "primary",
            EventId = "series123",
            Recurrence = new RecurrenceRule { Frequency = "WEEKLY", WeekStart = "SU", BySetPos = new() { 1 } },
        });

        Assert.Contains("\"recurrence\":{\"frequency\":\"WEEKLY\",\"bySetPos\":[1],\"weekStart\":\"SU\"}", handler.Requests[0].Body);
    }

    [Fact]
    public void RecurrenceRule_NewFieldsAreNullByDefaultAndRoundTrip()
    {
        Assert.Null(new RecurrenceRule().BySetPos);
        Assert.Null(new RecurrenceRule().WeekStart);

        var rule = new RecurrenceRule { Frequency = "YEARLY", ByDay = new() { "-1FR" }, BySetPos = new() { 1 }, WeekStart = "SU" };
        var json = JsonSerializer.Serialize(rule, ApiClient.JsonOptions);
        Assert.Equal("""{"frequency":"YEARLY","byDay":["-1FR"],"bySetPos":[1],"weekStart":"SU"}""", json);
        var read = JsonSerializer.Deserialize<RecurrenceRule>(json, ApiClient.JsonOptions)!;
        Assert.Equal(new[] { 1 }, read.BySetPos);
        Assert.Equal("SU", read.WeekStart);
    }

    // ---- the recurrence to read ----------------------------------------------------------------

    [Fact]
    public async Task ListAsync_ReturnsRecurrenceOnMastersOnly()
    {
        var (client, _) = Setup((HttpStatusCode.OK,
            "{\"events\":[" + SeriesMaster + ","
            + """{"id":"series123_20270309","provider":"google","calendarId":"primary","title":"Review","recurringEventId":"series123"},"""
            + """{"id":"single","provider":"google","calendarId":"primary","title":"Once"},"""
            + """{"id":"fast","provider":"microsoft","calendarId":"cal","title":"Every 30 min","recurrence":{"exceptions":[],"lossy":true}},"""
            + """{"id":"cal1","provider":"apple","calendarId":"cal","title":"Daily","recurrence":{"frequency":"DAILY","count":3,"until":"20271231T000000Z"}}"""
            + "]}"));
        using var _ = client;

        var result = await client.Events.ListAsync(new EventListParams { SingleEvents = false });

        Assert.Equal(5, result.Events.Count);
        var master = result.Events[0].Recurrence!;
        Assert.Equal("MONTHLY", master.Frequency);
        Assert.Equal(1, master.Interval);
        Assert.Null(master.Count);
        Assert.Null(master.Until);
        Assert.Equal(new[] { "MO", "TU", "WE", "TH", "FR" }, master.ByDay);
        Assert.Null(master.ByMonthDay);
        Assert.Null(master.ByMonth);
        Assert.Equal(new[] { -1 }, master.BySetPos);
        Assert.Equal("MO", master.WeekStart);
        Assert.Equal(new[] { "20270427T080000Z", "20270528T080000Z" }, master.Exceptions);
        Assert.True(master.Lossy);

        Assert.Null(result.Events[1].Recurrence);
        Assert.Equal("series123", result.Events[1].RecurringEventId);
        Assert.Null(result.Events[2].Recurrence);

        var fast = result.Events[3].Recurrence!;
        Assert.Null(fast.Frequency);
        Assert.True(fast.Lossy);
        Assert.Empty(fast.Exceptions);

        var daily = result.Events[4].Recurrence!;
        Assert.Equal(3, daily.Count);
        Assert.Equal("20271231T000000Z", daily.Until);
        Assert.False(daily.Lossy);
        Assert.Empty(daily.Exceptions);
    }

    [Fact]
    public void EventRecurrence_ReadsAbsentAndNullFieldsAsEmptyAndIgnoresUnknownFields()
    {
        var r = JsonSerializer.Deserialize<EventRecurrence>(
            """{"frequency":"DAILY","exceptions":null,"lossy":null,"somethingNew":{"a":1}}""", ApiClient.JsonOptions)!;
        Assert.Equal("DAILY", r.Frequency);
        Assert.NotNull(r.Exceptions);
        Assert.Empty(r.Exceptions);
        Assert.False(r.Lossy);
        Assert.Null(r.ByDay);

        var bare = JsonSerializer.Deserialize<EventRecurrence>("{}", ApiClient.JsonOptions)!;
        Assert.Null(bare.Frequency);
        Assert.Empty(bare.Exceptions);
        Assert.False(bare.Lossy);

        // The same through a plain serializer, as a caller might use.
        Assert.True(JsonSerializer.Deserialize<EventRecurrence>("""{"lossy":true}""", new JsonSerializerOptions { PropertyNameCaseInsensitive = true })!.Lossy);
    }

    [Fact]
    public async Task ToRule_SendsTheRuleBackWithoutExceptionsOrLossy()
    {
        var (client, handler) = Setup(
            (HttpStatusCode.OK, "{\"events\":[" + SeriesMaster + "]}"),
            (HttpStatusCode.OK, SeriesMaster));
        using var _ = client;
        var master = (await client.Events.ListAsync(new EventListParams { SingleEvents = false })).Events[0];

        await client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = master.Provider,
            CalendarId = master.CalendarId,
            EventId = master.Id,
            Recurrence = master.Recurrence!.ToRule(),
        });

        var body = JsonDocument.Parse(handler.Requests[1].Body!).RootElement.GetProperty("recurrence");
        Assert.Equal(
            """{"frequency":"MONTHLY","interval":1,"byDay":["MO","TU","WE","TH","FR"],"bySetPos":[-1],"weekStart":"MO"}""",
            body.GetRawText());
    }

    [Fact]
    public void ToRule_CopiesEveryRuleFieldAndSharesNoLists()
    {
        var r = new EventRecurrence
        {
            Frequency = "YEARLY",
            Interval = 2,
            Count = 4,
            Until = "20301231",
            ByDay = new() { "-1FR" },
            ByMonthDay = new() { 1 },
            ByMonth = new() { 3 },
            BySetPos = new() { 1 },
            WeekStart = "SU",
            Exceptions = new() { "20270427T080000Z" },
            Lossy = true,
        };

        var rule = r.ToRule();

        Assert.Equal("YEARLY", rule.Frequency);
        Assert.Equal(2, rule.Interval);
        Assert.Equal(4, rule.Count);
        Assert.Equal("20301231", rule.Until);
        Assert.Equal(new[] { "-1FR" }, rule.ByDay);
        Assert.Equal(new[] { 1 }, rule.ByMonthDay);
        Assert.Equal(new[] { 3 }, rule.ByMonth);
        Assert.Equal(new[] { 1 }, rule.BySetPos);
        Assert.Equal("SU", rule.WeekStart);
        rule.ByDay!.Add("MO");
        Assert.Equal(new[] { "-1FR" }, r.ByDay);

        var empty = new EventRecurrence { Frequency = "DAILY" }.ToRule();
        Assert.Null(empty.ByDay);
        Assert.Null(empty.BySetPos);
        Assert.Null(empty.Interval);
        Assert.Null(new EventRecurrence { Lossy = true }.ToRule().Frequency);
    }

    [Fact]
    public void ACalendarEventWithARecurrence_ReadsBackAfterSerializing()
    {
        var evt = JsonSerializer.Deserialize<CalendarEvent>(SeriesMaster, ApiClient.JsonOptions)!;
        var back = JsonSerializer.Deserialize<CalendarEvent>(JsonSerializer.Serialize(evt, ApiClient.JsonOptions), ApiClient.JsonOptions)!;

        Assert.Equal(new[] { "20270427T080000Z", "20270528T080000Z" }, back.Recurrence!.Exceptions);
        Assert.True(back.Recurrence.Lossy);
        Assert.Equal(new[] { -1 }, back.Recurrence.BySetPos);
    }

    // ---- removing a rule on update -------------------------------------------------------------

    [Fact]
    public async Task UpdateAsync_RemoveRecurrenceSendsNull()
    {
        var (client, handler) = Setup((HttpStatusCode.OK, """{"id":"series123","provider":"google","calendarId":"primary","title":"Review"}"""));
        using var _ = client;

        var updated = await client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = Provider.Google,
            CalendarId = "primary",
            EventId = "series123",
            Title = "Review",
            RemoveRecurrence = true,
        });

        Assert.Null(updated.Recurrence);
        Assert.Equal(HttpMethod.Put, handler.Requests[0].Method);
        Assert.EndsWith("/event", handler.Requests[0].Uri.AbsolutePath);
        Assert.Equal(
            """{"eventId":"series123","provider":"google","calendarId":"primary","title":"Review","start":"0001-01-01T00:00:00","end":"0001-01-01T00:00:00","recurrence":null}""",
            handler.Requests[0].Body);
    }

    [Fact]
    public async Task UpdateAsync_RemoveRecurrenceChangesNothingButTheRecurrenceKey()
    {
        var (client, handler) = Setup((HttpStatusCode.OK, "{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"), (HttpStatusCode.OK, "{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        using var _ = client;
        var data = RecurrenceCompatCases.UpdateFull();
        data.Recurrence = null;

        await client.Events.UpdateAsync(data);
        data.RemoveRecurrence = true;
        await client.Events.UpdateAsync(data);

        var without = handler.Requests[0].Body!;
        var removing = handler.Requests[1].Body!;
        Assert.DoesNotContain("recurrence", without);
        Assert.DoesNotContain("removeRecurrence", removing, StringComparison.OrdinalIgnoreCase);
        // The key sits where the rule does: between attendees and custom.
        Assert.Equal(without.Replace("\"attendees\":[\"a@x.com\"],", "\"attendees\":[\"a@x.com\"],\"recurrence\":null,"), removing);
    }

    [Fact]
    public async Task UpdateAsync_SendsNoRecurrenceKeyWhenRemoveRecurrenceIsFalse()
    {
        var (client, handler) = Setup((HttpStatusCode.OK, "{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"), (HttpStatusCode.OK, "{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        using var _ = client;

        await client.Events.UpdateAsync(RecurrenceCompatCases.UpdateMin());
        var explicitFalse = RecurrenceCompatCases.UpdateMin();
        explicitFalse.RemoveRecurrence = false;
        await client.Events.UpdateAsync(explicitFalse);

        Assert.DoesNotContain("recurrence", handler.Requests[0].Body);
        Assert.DoesNotContain("recurrence", handler.Requests[1].Body);
    }

    [Fact]
    public void RemoveRecurrence_IsNotAJsonFieldOfItsOwn()
    {
        var data = RecurrenceCompatCases.UpdateMin();
        data.RemoveRecurrence = true;

        foreach (var options in new[] { ApiClient.JsonOptions, new JsonSerializerOptions() })
        {
            Assert.DoesNotContain("emoveRecurrence", JsonSerializer.Serialize(data, options));
        }
        Assert.False(JsonSerializer.Deserialize<EventUpdateData>("""{"removeRecurrence":true}""", ApiClient.JsonOptions)!.RemoveRecurrence);
    }

    [Fact]
    public async Task UpdateAsync_RemoveRecurrenceIsResentAfterATokenRefresh()
    {
        var (client, handler) = Setup(
            (HttpStatusCode.Unauthorized, """{"message":"expired"}"""),
            (HttpStatusCode.OK, """{"access_token":"at2","token_type":"Bearer","expires_in":3600}"""),
            (HttpStatusCode.OK, """{"id":"series123","provider":"google","calendarId":"c1"}"""));
        using var _ = client;

        await client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = Provider.Google,
            CalendarId = "c1",
            EventId = "series123",
            RemoveRecurrence = true,
        });

        Assert.Equal(3, handler.Requests.Count);
        Assert.EndsWith("\"recurrence\":null}", handler.Requests[0].Body);
        Assert.Equal(handler.Requests[0].Body, handler.Requests[2].Body);
        Assert.Equal("Bearer at2", handler.Requests[2].Headers["Authorization"]);
    }

    [Fact]
    public async Task UpdateAsync_RemoveRecurrenceWithARecurrenceThrowsBeforeAnyRequest()
    {
        var (client, handler) = Setup();
        using var _ = client;

        var ex = await Assert.ThrowsAsync<ValidationException>(() => client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = Provider.Google,
            CalendarId = "c1",
            EventId = "e1",
            Recurrence = new RecurrenceRule { Frequency = "DAILY" },
            RemoveRecurrence = true,
        }));

        Assert.Null(ex.Reason);
        Assert.Equal("VALIDATION_ERROR", ex.CodeString);
        Assert.Empty(handler.Requests);
    }

    // ---- update modes --------------------------------------------------------------------------

    [Fact]
    public async Task UpdateAsync_FollowingReturnsTheNewSeries()
    {
        var (client, handler) = Setup((HttpStatusCode.OK, """
            {"id":"newSeries456","provider":"google","calendarId":"primary","title":"Review",
             "recurrence":{"frequency":"WEEKLY","exceptions":[],"lossy":false}}
            """));
        using var _ = client;

        var updated = await client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = Provider.Google,
            CalendarId = "primary",
            EventId = "occurrence789",
            RecurringEventId = "series123",
            UpdateMode = "following",
            Location = "Room B",
        });

        Assert.Equal("newSeries456", updated.Id);
        Assert.Equal("WEEKLY", updated.Recurrence!.Frequency);
        var body = JsonDocument.Parse(handler.Requests[0].Body!).RootElement;
        Assert.Equal("occurrence789", body.GetProperty("eventId").GetString());
        Assert.Equal("series123", body.GetProperty("recurringEventId").GetString());
        Assert.Equal("following", body.GetProperty("updateMode").GetString());
    }

    // ---- the error reason ----------------------------------------------------------------------

    private static async Task<ValidationException> FailWith(HttpStatusCode status, string body)
    {
        var (client, _) = Setup((status, body));
        using var _ = client;
        return await Assert.ThrowsAsync<ValidationException>(() => client.Events.UpdateAsync(new EventUpdateData
        {
            Provider = Provider.Google,
            CalendarId = "c",
            EventId = "e",
            Recurrence = new RecurrenceRule { Frequency = "DAILY" },
        }));
    }

    [Theory]
    [InlineData("recurrence_invalid")]
    [InlineData("recurrence_unsupported")]
    public async Task ValidationException_ReasonIsTheCodeOfTheResponse(string code)
    {
        var ex = await FailWith(HttpStatusCode.BadRequest, $$"""{"message":"recurrence.count and recurrence.until cannot both be set (RFC 5545).","code":"{{code}}"}""");

        Assert.Equal(code, ex.Reason);
        Assert.Equal("recurrence.count and recurrence.until cannot both be set (RFC 5545).", ex.Message);
        Assert.Equal("VALIDATION_ERROR", ex.CodeString);
    }

    [Fact]
    public async Task ValidationException_ReasonIsNullWithoutAStringCode()
    {
        Assert.Null((await FailWith(HttpStatusCode.BadRequest, """{"message":"bad"}""")).Reason);
        Assert.Null((await FailWith(HttpStatusCode.BadRequest, """{"message":"bad","code":42}""")).Reason);
        Assert.Null((await FailWith(HttpStatusCode.BadRequest, """{"message":"bad","code":null}""")).Reason);
        Assert.Null((await FailWith(HttpStatusCode.BadRequest, "not json")).Reason);
        Assert.Equal("recurrence_invalid", (await FailWith((HttpStatusCode)422, """{"message":"bad","code":"recurrence_invalid"}""")).Reason);
    }

    [Fact]
    public void ValidationException_TheNewConstructorCarriesDetailsAndReason()
    {
        using var doc = JsonDocument.Parse("""{"a":1}""");
        var ex = new ValidationException("m", doc.RootElement.Clone(), "recurrence_invalid");

        Assert.Equal("recurrence_invalid", ex.Reason);
        Assert.Equal(1, ex.Details!.Value.GetProperty("a").GetInt32());
        Assert.Null(new ValidationException("m").Reason);
        Assert.Null(new ValidationException("m", null).Reason);
    }
}
