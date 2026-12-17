using System.Text.Json;
using Microsoft.AspNetCore.Http;
using Mobiscroll.Connect;
using Mobiscroll.Connect.DependencyInjection;
using Mobiscroll.Connect.Exceptions;
using Mobiscroll.Connect.Models;

var builder = WebApplication.CreateBuilder(args);
builder.Services.AddHttpContextAccessor();
builder.Services.AddMobiscrollConnect(o =>
{
    o.ClientId = builder.Configuration["Mobiscroll:ClientId"]
        ?? throw new InvalidOperationException("Set Mobiscroll:ClientId in appsettings.Development.json");
    o.ClientSecret = builder.Configuration["Mobiscroll:ClientSecret"]
        ?? throw new InvalidOperationException("Set Mobiscroll:ClientSecret in appsettings.Development.json");
    o.RedirectUri = builder.Configuration["Mobiscroll:RedirectUri"]
        ?? "http://localhost:5050/callback";
});

var app = builder.Build();
app.UseStaticFiles();

// ── Shared JSON options ─────────────────────────────────────────────────────
var jsonOpts = new JsonSerializerOptions(JsonSerializerDefaults.Web) { WriteIndented = true };

// ── Token helpers (httpOnly cookies) ───────────────────────────────────────
static TokenResponse? ReadTokens(HttpContext ctx)
{
    var at = ctx.Request.Cookies["access_token"];
    var rt = ctx.Request.Cookies["refresh_token"];
    if (string.IsNullOrEmpty(at) && string.IsNullOrEmpty(rt)) return null;
    return new TokenResponse { AccessToken = at ?? string.Empty, RefreshToken = rt, TokenType = "Bearer" };
}

static void WriteTokens(HttpContext ctx, TokenResponse tokens)
{
    if (!string.IsNullOrEmpty(tokens.AccessToken))
        ctx.Response.Cookies.Append("access_token", tokens.AccessToken,
            new CookieOptions { HttpOnly = true, SameSite = SameSiteMode.Lax, Path = "/", MaxAge = TimeSpan.FromDays(7) });
    if (!string.IsNullOrEmpty(tokens.RefreshToken))
        ctx.Response.Cookies.Append("refresh_token", tokens.RefreshToken,
            new CookieOptions { HttpOnly = true, SameSite = SameSiteMode.Lax, Path = "/", MaxAge = TimeSpan.FromDays(30) });
}

static void ClearTokens(HttpContext ctx)
{
    ctx.Response.Cookies.Delete("access_token");
    ctx.Response.Cookies.Delete("refresh_token");
}

static MobiscrollConnectClient Bind(MobiscrollConnectClient client, TokenResponse tokens, HttpContext ctx)
{
    client.SetCredentials(tokens);
    client.OnTokensRefreshed(t => WriteTokens(ctx, t));
    return client;
}

// ── Shared HTML shell ───────────────────────────────────────────────────────
static string H(string? s) => System.Net.WebUtility.HtmlEncode(s ?? string.Empty);

// ── SDK errors keep their meaning ───────────────────────────────────────────
// The HTTP status to answer an SDK error with, so the browser sees what the API said
// (a refused rule is a 400, an expired token a 401, a provider outage a 502). The SDK's own
// argument errors (ArgumentException, ArgumentNullException) are 400. CalendarPermissionException
// derives from AuthenticationException, so it has to come first.
static IResult SdkError(Exception ex)
{
    var status = ex switch
    {
        ArgumentException => StatusCodes.Status400BadRequest,
        ValidationException => StatusCodes.Status400BadRequest,
        CalendarPermissionException => StatusCodes.Status403Forbidden,
        AuthenticationException => StatusCodes.Status401Unauthorized,
        NotFoundException => StatusCodes.Status404NotFound,
        RateLimitException => StatusCodes.Status429TooManyRequests,
        ServerException or NetworkException => StatusCodes.Status502BadGateway,
        _ => StatusCodes.Status500InternalServerError,
    };
    return ex is ValidationException { Reason: { } reason }
        ? Results.Json(new { error = ex.Message, reason }, statusCode: status)
        : Results.Json(new { error = ex.Message }, statusCode: status);
}

// ── Reading the event being edited ──────────────────────────────────────────
// One event by id; null when it is missing or cannot be read. With singleEvents false the API
// returns series masters and single events only, so an occurrence is read with singleEvents true,
// inside a window (the API's default window when none is given).
static async Task<CalendarEvent?> FindEvent(
    MobiscrollConnectClient client, string? provider, string? calendarId, string? eventId,
    bool singleEvents, DateTime? start = null, DateTime? end = null)
{
    if (string.IsNullOrEmpty(provider) || string.IsNullOrEmpty(calendarId) || string.IsNullOrEmpty(eventId))
        return null;
    try
    {
        var wire = ProviderExtensions.FromWireString(provider).ToWireString();
        var result = await client.Events.ListAsync(new EventListParams
        {
            EventIds = new() { [wire] = new() { [calendarId] = new() { eventId } } },
            SingleEvents = singleEvents,
            Start = start,
            End = end,
        });
        return result.Events.FirstOrDefault(e => e.Id == eventId);
    }
    catch (Exception ex) when (ex is MobiscrollConnectException or ArgumentException)
    {
        return null;
    }
}

// An occurrence, read inside a day around the start the events list passed (else the API's default window).
static Task<CalendarEvent?> FindOccurrence(
    MobiscrollConnectClient client, string? provider, string? calendarId, string? eventId, string? occurrenceStart)
{
    if (DateTime.TryParse(occurrenceStart, System.Globalization.CultureInfo.InvariantCulture,
            System.Globalization.DateTimeStyles.AdjustToUniversal | System.Globalization.DateTimeStyles.AssumeUniversal, out var around))
        return FindEvent(client, provider, calendarId, eventId, true, around.AddDays(-1), around.AddDays(1));
    return FindEvent(client, provider, calendarId, eventId, true);
}

// A datetime-local value in UTC (the form sends it back with a Z).
static string EditTime(DateTime value)
{
    var utc = value.Kind == DateTimeKind.Unspecified ? DateTime.SpecifyKind(value, DateTimeKind.Utc) : value.ToUniversalTime();
    return utc.ToString("yyyy-MM-ddTHH:mm", System.Globalization.CultureInfo.InvariantCulture);
}

static string Layout(string title, string activePage, string body, bool loggedIn = false) => $"""
    <!doctype html>
    <html lang="en">
    <head>
      <meta charset="utf-8">
      <meta name="viewport" content="width=device-width,initial-scale=1">
      <title>{H(title)} — Mobiscroll Connect .NET</title>
      <link rel="stylesheet" href="/app.css">
    </head>
    <body>
      <header class="nav-header">
        <h2>Mobiscroll Connect — .NET SDK demo</h2>
        <nav class="nav-menu">
          <a href="/" class="{(activePage == "home" ? "active" : "")}">Home</a>
          <a href="/calendars" class="{(activePage == "calendars" ? "active" : "")}">Calendars</a>
          <a href="/events" class="{(activePage == "events" ? "active" : "")}">Events</a>
          <a href="/event-edit" class="{(activePage == "event-edit" ? "active" : "")}">Event Edit</a>
          {(loggedIn ? """<a href="/logout" style="background:#dc3545">Logout</a>""" : "")}
        </nav>
      </header>
      <main class="page">
        {body}
      </main>
    </body>
    </html>
    """;

// ── HOME ────────────────────────────────────────────────────────────────────
app.MapGet("/", (MobiscrollConnectClient client, HttpContext ctx) =>
{
    var tokens = ReadTokens(ctx);
    var authUrl = client.Auth.GenerateAuthUrl(new AuthorizeParams
    {
        UserId = "demo-user",
        Lng = ctx.Request.Query["lng"], // optional: try /?lng=es — languages: https://mobiscroll.com/docs/connect/localization#supported-languages
        Providers = "google,microsoft,apple,caldav",
    });

    var body = tokens is null
        ? $"""
          <div class="alert alert-info">
            <strong>Not connected.</strong> Connect a calendar account to get started.
          </div>
          <a href="{H(authUrl)}" class="btn btn-primary">Connect calendar account</a>
          """
        : """
          <div class="alert alert-success">
            <strong>Connected!</strong> You have an active session.
          </div>
          <p>
            <a href="/calendars" class="btn btn-primary" style="margin-right:.5rem">View Calendars</a>
            <a href="/events"    class="btn btn-primary" style="margin-right:.5rem">View Events</a>
            <a href="/event-edit" class="btn btn-primary">Create / Edit Event</a>
          </p>
          """;

    return Results.Content(Layout("Home", "home", body, tokens is not null), "text/html");
});

// ── CALLBACK ────────────────────────────────────────────────────────────────
app.MapGet("/callback", async (string? code, string? error, MobiscrollConnectClient client, HttpContext ctx) =>
{
    if (!string.IsNullOrEmpty(error))
        return Results.Content(
            Layout("Error", "", $"<div class='alert alert-error'>OAuth error: {H(error)}</div>"), "text/html");
    if (string.IsNullOrEmpty(code))
        return Results.BadRequest("Missing ?code");

    var tokens = await client.Auth.GetTokenAsync(code);
    WriteTokens(ctx, tokens);
    return Results.Redirect("/calendars");
});

// ── LOGOUT ──────────────────────────────────────────────────────────────────
app.MapGet("/logout", (HttpContext ctx) =>
{
    ClearTokens(ctx);
    return Results.Redirect("/");
});

// ── CALENDARS PAGE ──────────────────────────────────────────────────────────
app.MapGet("/calendars", async (MobiscrollConnectClient client, HttpContext ctx) =>
{
    var tokens = ReadTokens(ctx);
    if (tokens is null) return Results.Redirect("/");
    Bind(client, tokens, ctx);

    IReadOnlyList<Calendar>? calendars = null;
    string? errorMsg = null;
    try { calendars = await client.Calendars.ListAsync(); }
    catch (Exception ex) { errorMsg = ex.Message; }

    var rows = calendars?.Count > 0
        ? string.Join("", calendars.Select(c => $"""
            <tr>
              <td><span class="provider-badge provider-{c.Provider.ToWireString()}">{c.Provider.ToWireString()}</span></td>
              <td class="event-title">{H(c.Title)}</td>
              <td><code style="font-size:.75rem">{H(c.Id)}</code></td>
              <td>{H(c.TimeZone)}</td>
              <td><a href="/event-edit?calendarId={Uri.EscapeDataString(c.Id)}&provider={c.Provider.ToWireString()}">create event</a></td>
            </tr>
            """))
        : "<tr><td colspan='5' style='text-align:center;color:#6b7280;padding:2rem'>No calendars found.</td></tr>";

    var body = $"""
        <h1>Calendars</h1>
        {(errorMsg is not null ? $"<div class='alert alert-error'>{H(errorMsg)}</div>" : "")}
        <div class="events-table-wrap">
          <table>
            <thead><tr><th>Provider</th><th>Title</th><th>ID</th><th>Timezone</th><th></th></tr></thead>
            <tbody>{rows}</tbody>
          </table>
        </div>
        """;

    return Results.Content(Layout("Calendars", "calendars", body, true), "text/html");
});

// ── EVENTS PAGE ─────────────────────────────────────────────────────────────
app.MapGet("/events", async (
    HttpContext ctx,
    MobiscrollConnectClient client,
    string? start, string? end, int? pageSize, bool? singleEvents, string? nextPageToken) =>
{
    var tokens = ReadTokens(ctx);
    if (tokens is null) return Results.Redirect("/");
    Bind(client, tokens, ctx);

    var now = DateTime.UtcNow;
    var startDt = string.IsNullOrEmpty(start)
        ? now.AddDays(-31)
        : DateTime.TryParse(start, out var sd) ? sd.ToUniversalTime() : now.AddDays(-31);
    var endDt = string.IsNullOrEmpty(end)
        ? now.AddDays(90)
        : DateTime.TryParse(end, out var ed) ? ed.ToUniversalTime() : now.AddDays(90);
    var ps = Math.Clamp(pageSize ?? 100, 1, 1000);
    var single = singleEvents ?? true;

    EventsListResponse? result = null;
    string? errorMsg = null;
    try
    {
        result = await client.Events.ListAsync(new EventListParams
        {
            Start = startDt,
            End = endDt,
            PageSize = ps,
            SingleEvents = single,
            NextPageToken = nextPageToken,
        });
    }
    catch (Exception ex) { errorMsg = ex.Message; }

    var startVal = startDt.ToString("yyyy-MM-ddTHH:mm");
    var endVal = endDt.ToString("yyyy-MM-ddTHH:mm");

    var rows = result?.Events.Count > 0
        ? string.Join("", result.Events.Select(e => $"""
            <tr>
              <td><span class="provider-badge provider-{e.Provider.ToWireString()}">{e.Provider.ToWireString()}</span></td>
              <td>
                <div class="event-title">{H(e.Title)}</div>
                <div class="event-meta">{H(e.CalendarId)}</div>
              </td>
              <td>{e.Start:yyyy-MM-dd HH:mm}<br><span class="event-meta">→ {e.End:HH:mm}</span></td>
              <td>{(e.AllDay ? "<span style='color:#6b7280;font-size:.8rem'>all day</span>" : "")}</td>
              <td><a href="/event-edit?eventId={Uri.EscapeDataString(e.Id)}&calendarId={Uri.EscapeDataString(e.CalendarId)}&provider={e.Provider.ToWireString()}{(e.RecurringEventId is { Length: > 0 } rid ? $"&recurringEventId={Uri.EscapeDataString(rid)}&start={Uri.EscapeDataString(EditTime(e.Start) + ":00Z")}" : "")}">edit</a></td>
            </tr>
            """))
        : "<tr><td colspan='5' style='text-align:center;color:#6b7280;padding:2rem'>No events found for this range.</td></tr>";

    var nextPageQs = string.IsNullOrEmpty(result?.NextPageToken) ? "" :
        $"start={Uri.EscapeDataString(startVal)}&end={Uri.EscapeDataString(endVal)}&pageSize={ps}&singleEvents={single}&nextPageToken={Uri.EscapeDataString(result.NextPageToken)}";

    var eventsJson = result is not null
        ? H(JsonSerializer.Serialize(result, jsonOpts))
        : "";

    var body = $"""
        <h1>Events</h1>

        <div class="filter-form">
          <form method="get" action="/events">
            <div class="filter-row">
              <div class="filter-group">
                <label for="start">Start date</label>
                <input type="datetime-local" id="start" name="start" value="{startVal}">
              </div>
              <div class="filter-group">
                <label for="end">End date</label>
                <input type="datetime-local" id="end" name="end" value="{endVal}">
              </div>
              <div class="filter-group">
                <label for="pageSize">Page size</label>
                <input type="number" id="pageSize" name="pageSize" min="1" max="1000" value="{ps}">
              </div>
              <button type="submit" class="btn btn-primary">Load</button>
            </div>
            <div class="checkbox-group">
              <input type="checkbox" id="singleEvents" name="singleEvents" value="true" {(single ? "checked" : "")}>
              <label for="singleEvents">Single Events (expand recurring)</label>
            </div>
          </form>
        </div>

        <div class="api-info">
          <span class="api-badge">GET</span>
          <span class="api-url">/events?start={H(startVal)}&amp;end={H(endVal)}&amp;pageSize={ps}&amp;singleEvents={single}{(nextPageToken is not null ? "&amp;nextPageToken=…" : "")}</span>
        </div>

        {(errorMsg is not null ? $"<div class='alert alert-error'>{H(errorMsg)}</div>" : "")}

        <div class="events-table-wrap">
          <table>
            <thead><tr><th>Provider</th><th>Title / Calendar</th><th>Start → End</th><th></th><th></th></tr></thead>
            <tbody>{rows}</tbody>
          </table>
        </div>

        {(result?.Events.Count > 0 ? $"""
          <details style="margin-top:1.5rem">
            <summary style="cursor:pointer;font-weight:600;color:#374151">Raw API response JSON</summary>
            <pre class="result-box">{eventsJson}</pre>
          </details>
          """ : "")}

        {(!string.IsNullOrEmpty(result?.NextPageToken) ? $"""
          <div class="pagination-bar">
            <a href="/events?{H(nextPageQs)}" class="btn btn-primary">Load next page →</a>
          </div>
          """ : "")}
        """;

    return Results.Content(Layout("Events", "events", body, true), "text/html");
});

// ── EVENT EDIT PAGE ─────────────────────────────────────────────────────────
app.MapGet("/event-edit", async (
    HttpContext ctx,
    MobiscrollConnectClient client,
    string? eventId, string? calendarId, string? provider, string? recurringEventId, string? start) =>
{
    var tokens = ReadTokens(ctx);
    if (tokens is null) return Results.Redirect("/");
    Bind(client, tokens, ctx);

    IReadOnlyList<Calendar> calendars = new List<Calendar>();
    try { calendars = await client.Calendars.ListAsync(); }
    catch { /* show empty dropdown */ }

    // The event being edited, and the rule of its series: the event's own when it is a series master,
    // else its series' (by recurringEventId). The form sends the rule back only when it is the event's own;
    // for an occurrence the box is shown unticked.
    var evt = await FindEvent(client, provider, calendarId, eventId, false)
        ?? await FindOccurrence(client, provider, calendarId, eventId, start);
    var rec = evt?.Recurrence;
    var recurrenceIsOwn = rec is not null;
    var seriesId = recurringEventId ?? "";
    if (!recurrenceIsOwn)
    {
        if (seriesId.Length == 0 && evt?.RecurringEventId is { Length: > 0 } rid) seriesId = rid;
        rec = (await FindEvent(client, provider, calendarId, seriesId, false))?.Recurrence;
    }

    var now = DateTime.UtcNow;
    var defaultStart = now.ToString("yyyy-MM-ddTHH:mm");
    var defaultEnd = now.AddHours(1).ToString("yyyy-MM-ddTHH:mm");
    var startValue = evt is not null ? EditTime(evt.Start) : defaultStart;
    var endValue = evt is not null ? EditTime(evt.End) : defaultEnd;
    var titleValue = evt is not null ? evt.Title : "Weekly Team Meeting";
    var descriptionValue = evt is not null ? evt.Description : "Discuss project updates and blockers.";
    var attendeesValue = string.Join("\n", (evt?.Attendees ?? new List<EventAttendee>())
        .Select(a => a.Email).Where(e => !string.IsNullOrEmpty(e)));
    var recurrenceLabel = recurrenceIsOwn ? "Recurrence" : rec is not null ? "Recurrence (loaded from the series)" : "Add Recurrence";
    static string Join<T>(IEnumerable<T>? items) => string.Join(",", items ?? Array.Empty<T>());
    static string Sel(string? actual, string option) => actual == option ? "selected" : "";

    // Calendar options for the initial server-rendered dropdown (filtered by provider if supplied)
    var calOptions = string.Join("", calendars
        .Where(c => string.IsNullOrEmpty(provider) || c.Provider.ToWireString() == provider)
        .Select(c => $"""<option value="{H(c.Id)}" {(c.Id == calendarId ? "selected" : "")}>{H(c.Title)} ({c.Provider.ToWireString()})</option>"""));

    // Full calendar list as JSON for the provider-change JS dropdown
    var calJson = JsonSerializer.Serialize(
        calendars.Select(c => new { id = c.Id, title = c.Title, provider = c.Provider.ToWireString() }));

    var body = $"""
        <h1>Create / Edit Event</h1>

        <div id="result-box" class="alert" style="display:none"></div>

        <form class="event-form" id="event-form">

          <div class="form-section">
            <h3 class="section-title">Event Settings</h3>
            <div class="form-row">
              <div class="form-group">
                <label for="provider">Provider *</label>
                <select id="provider" name="provider" required>
                  <option value="">Select provider…</option>
                  <option value="google"    {(provider == "google" ? "selected" : "")}>Google</option>
                  <option value="microsoft" {(provider == "microsoft" ? "selected" : "")}>Microsoft</option>
                  <option value="apple"     {(provider == "apple" ? "selected" : "")}>Apple</option>
                  <option value="caldav"    {(provider == "caldav" ? "selected" : "")}>CalDAV</option>
                </select>
              </div>
              <div class="form-group">
                <label for="mode">Update / Delete Mode</label>
                <select id="mode" name="mode">
                  <option value="this">This event only</option>
                  <option value="following">This and following</option>
                  <option value="all">All events in series</option>
                </select>
              </div>
            </div>
            <div class="form-group">
              <label for="eventId">Event ID</label>
              <input type="text" id="eventId" name="eventId" value="{H(eventId ?? "")}" placeholder="Leave blank to create a new event">
              <div class="help-text">Leave blank to create · fill in to update/delete</div>
            </div>
            <div class="form-group">
              <label for="recurringEventId">Recurring Event ID</label>
              <input type="text" id="recurringEventId" name="recurringEventId" value="{H(seriesId)}" placeholder="Only for recurring event instances">
              <div class="help-text">Only needed when editing a specific instance of a recurring event</div>
            </div>
            <div class="form-group">
              <label for="calendarId">Calendar *</label>
              <select id="calendarId" name="calendarId" required>
                <option value="">Select a calendar…</option>
                {calOptions}
              </select>
            </div>
          </div>

          <div class="form-section">
            <h3 class="section-title">Event Details</h3>
            <div class="form-group">
              <label for="title">Title *</label>
              <input type="text" id="title" name="title" value="{H(titleValue)}" required>
            </div>
            <div class="form-group">
              <label for="description">Description</label>
              <textarea id="description" name="description">{H(descriptionValue)}</textarea>
            </div>
            <div class="form-group">
              <label for="location">Location</label>
              <input type="text" id="location" name="location" value="{H(evt?.Location)}" placeholder="Conference Room A">
            </div>
            <div class="form-group">
              <label for="attendees">Attendees</label>
              <textarea id="attendees" name="attendees" placeholder="email1@example.com&#10;email2@example.com">{H(attendeesValue)}</textarea>
              <div class="help-text">One email address per line</div>
            </div>
          </div>

          <div class="form-section">
            <h3 class="section-title">Date &amp; Time</h3>
            <div class="checkbox-group" style="margin-bottom:.9rem">
              <input type="checkbox" id="allDay" name="allDay" {(evt?.AllDay == true ? "checked" : "")}>
              <label for="allDay">All-day event</label>
            </div>
            <div class="form-row">
              <div class="form-group">
                <label for="startDate">Start *</label>
                <input type="datetime-local" id="startDate" name="startDate" value="{startValue}" required>
              </div>
              <div class="form-group">
                <label for="endDate">End *</label>
                <input type="datetime-local" id="endDate" name="endDate" value="{endValue}" required>
              </div>
            </div>
          </div>

          <div class="form-section">
            <div class="recurrence-toggle" onclick="toggleRecurrence()">
              <input type="checkbox" id="recurrenceEnabled" name="recurrenceEnabled" onclick="event.stopPropagation();toggleRecurrence()" {(recurrenceIsOwn ? "checked" : "")}>
              <label for="recurrenceEnabled">{recurrenceLabel}</label>
            </div>
            {(rec is not null && !recurrenceIsOwn ? """<div class="help-text">The rule of this occurrence's series. Tick the box to send it, with the mode "This and following" or "All events in series".</div>""" : "")}
            {(rec is { Lossy: true } ? """<div class="help-text">This rule has parts Connect cannot describe; sending it back is refused. Change it before saving.</div>""" : "")}
            <div id="recurrenceContent" class="recurrence-content{(recurrenceIsOwn ? " show" : "")}">
              <div class="form-row">
                <div class="form-group">
                  <label for="frequency">Frequency</label>
                  <select id="frequency" name="frequency">
                    <option value="DAILY" {Sel(rec?.Frequency, "DAILY")}>Daily</option>
                    <option value="WEEKLY" {Sel(rec?.Frequency, "WEEKLY")}>Weekly</option>
                    <option value="MONTHLY" {Sel(rec?.Frequency, "MONTHLY")}>Monthly</option>
                    <option value="YEARLY" {Sel(rec?.Frequency, "YEARLY")}>Yearly</option>
                  </select>
                </div>
                <div class="form-group">
                  <label for="interval">Interval</label>
                  <input type="number" id="interval" name="interval" value="{rec?.Interval ?? 1}" min="1">
                  <div class="help-text">Repeat every N days/weeks/months</div>
                </div>
              </div>
              <div class="form-row">
                <div class="form-group">
                  <label for="count">Count</label>
                  <input type="number" id="count" name="count" value="{(rec is not null ? rec.Count?.ToString(System.Globalization.CultureInfo.InvariantCulture) : "3")}" min="1">
                  <div class="help-text">Number of occurrences (ignored when Until is set)</div>
                </div>
                <div class="form-group">
                  <label for="until">Until</label>
                  <input type="text" id="until" name="until" value="{H(rec?.Until)}" placeholder="20271231T235959Z">
                  <div class="help-text">Last possible start: YYYYMMDDTHHMMSSZ (UTC) or YYYYMMDD</div>
                </div>
              </div>
              <div class="form-group">
                <label for="byDay">By Day</label>
                <input type="text" id="byDay" name="byDay" value="{H(rec is not null ? Join(rec.ByDay) : "MO,TU,WE,TH,FR,SA,SU")}" placeholder="MO,TU,WE,TH,FR">
                <div class="help-text">Comma-separated: SU,MO,TU,WE,TH,FR,SA; monthly or yearly can take an ordinal, e.g. 2TU or -1FR</div>
              </div>
              <div class="form-row">
                <div class="form-group">
                  <label for="byMonthDay">By Month Day</label>
                  <input type="text" id="byMonthDay" name="byMonthDay" value="{H(Join(rec?.ByMonthDay))}" placeholder="15">
                  <div class="help-text">Comma-separated days of the month, e.g. 1,15 or -1 for the last</div>
                </div>
                <div class="form-group">
                  <label for="byMonth">By Month</label>
                  <input type="text" id="byMonth" name="byMonth" value="{H(Join(rec?.ByMonth))}" placeholder="3">
                  <div class="help-text">Comma-separated months, 1-12</div>
                </div>
              </div>
              <div class="form-row">
                <div class="form-group">
                  <label for="bySetPos">By Set Position</label>
                  <input type="text" id="bySetPos" name="bySetPos" value="{H(Join(rec?.BySetPos))}" placeholder="-1">
                  <div class="help-text">Comma-separated positions within each period, e.g. -1 for the last</div>
                </div>
                <div class="form-group">
                  <label for="weekStart">Week Start</label>
                  <select id="weekStart" name="weekStart">
                    <option value="">Default (Monday)</option>
                    <option value="MO" {Sel(rec?.WeekStart, "MO")}>Monday</option>
                    <option value="TU" {Sel(rec?.WeekStart, "TU")}>Tuesday</option>
                    <option value="WE" {Sel(rec?.WeekStart, "WE")}>Wednesday</option>
                    <option value="TH" {Sel(rec?.WeekStart, "TH")}>Thursday</option>
                    <option value="FR" {Sel(rec?.WeekStart, "FR")}>Friday</option>
                    <option value="SA" {Sel(rec?.WeekStart, "SA")}>Saturday</option>
                    <option value="SU" {Sel(rec?.WeekStart, "SU")}>Sunday</option>
                  </select>
                </div>
              </div>
            </div>
          </div>

          <div class="btn-group">
            <button type="submit" class="btn btn-primary" id="submitBtn">Create / Update Event</button>
            <button type="button" class="btn btn-danger" id="deleteBtn" onclick="handleDelete()">Delete Event</button>
          </div>

        </form>

        <script>window.CAL_DATA = {calJson};</script>
        <script src="/event-edit.js"></script>
        """;

    return Results.Content(Layout("Event Edit", "event-edit", body, true), "text/html");
});

// ── API: events (JSON, called by JS on event-edit page) ─────────────────────
app.MapPost("/api/events", async (HttpContext ctx, MobiscrollConnectClient client) =>
{
    var tokens = ReadTokens(ctx);
    if (tokens is null) return Results.Json(new { error = "Not authenticated" }, statusCode: 401);
    Bind(client, tokens, ctx);

    EventCreateData? body;
    try { body = await ctx.Request.ReadFromJsonAsync<EventCreateData>(); }
    catch { return Results.Json(new { error = "Invalid JSON body" }, statusCode: 400); }
    if (body is null) return Results.Json(new { error = "Missing body" }, statusCode: 400);

    try
    {
        var evt = await client.Events.CreateAsync(body);
        return Results.Json(evt);
    }
    catch (Exception ex) when (ex is MobiscrollConnectException or ArgumentException) { return SdkError(ex); }
    catch (Exception ex) { return Results.Json(new { error = ex.Message }, statusCode: 500); }
});

app.MapMethods("/api/events", new[] { "PUT" }, async (HttpContext ctx, MobiscrollConnectClient client) =>
{
    var tokens = ReadTokens(ctx);
    if (tokens is null) return Results.Json(new { error = "Not authenticated" }, statusCode: 401);
    Bind(client, tokens, ctx);

    EventUpdateData? body;
    try { body = await ctx.Request.ReadFromJsonAsync<EventUpdateData>(); }
    catch { return Results.Json(new { error = "Invalid JSON body" }, statusCode: 400); }
    if (body is null) return Results.Json(new { error = "Missing body" }, statusCode: 400);

    try
    {
        var evt = await client.Events.UpdateAsync(body);
        return Results.Json(evt);
    }
    catch (Exception ex) when (ex is MobiscrollConnectException or ArgumentException) { return SdkError(ex); }
    catch (Exception ex) { return Results.Json(new { error = ex.Message }, statusCode: 500); }
});

app.MapDelete("/api/events", async (HttpContext ctx, MobiscrollConnectClient client) =>
{
    var tokens = ReadTokens(ctx);
    if (tokens is null) return Results.Json(new { error = "Not authenticated" }, statusCode: 401);
    Bind(client, tokens, ctx);

    EventDeleteParams? body;
    try { body = await ctx.Request.ReadFromJsonAsync<EventDeleteParams>(); }
    catch { return Results.Json(new { error = "Invalid JSON body" }, statusCode: 400); }
    if (body is null) return Results.Json(new { error = "Missing body" }, statusCode: 400);

    try
    {
        await client.Events.DeleteAsync(body);
        return Results.Json(new { success = true });
    }
    catch (Exception ex) when (ex is MobiscrollConnectException or ArgumentException) { return SdkError(ex); }
    catch (Exception ex) { return Results.Json(new { error = ex.Message }, statusCode: 500); }
});

app.Run();
