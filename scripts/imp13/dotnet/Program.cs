// IMP-13 (1.8.0) live check for the .NET SDK: EventUpdateData.Clear removes the value of a field.
//
// Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
//   1. Events.CreateAsync with title, description, location, custom, availability, privacy, status and conference set
//   2. Events.UpdateAsync with a new title (Title, Start and End are always sent, so Start and End carry the values to keep)
//      -> every other field keeps its value
//   3. Events.UpdateAsync with Clear on the nine fields -> the values are removed / reset (1.7.x could not send null)
//   4. Events.DeleteAsync, then a read that must not find the event
// Each step is read back with Events.ListAsync. The event is deleted even when a check fails.
//
// Usage (.NET 8 SDK or later, from scripts/imp13/dotnet; DOTNET_ROLL_FORWARD=Major when only a newer runtime is installed):
//   CONNECT_TOKEN=<token> dotnet run -- --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
// The token is read from the environment, never printed or written. Hosts other than localhost are refused.
// Not checked here: the provider's own app, attendees (none on the event).
using System.Text.Json;
using System.Text.RegularExpressions;
using Mobiscroll.Connect;
using Mobiscroll.Connect.Models;

string? Opt(string name) => args.FirstOrDefault(a => a.StartsWith($"--{name}="))?[(name.Length + 3)..];
int Die(string m) { Console.Error.WriteLine(m); return 2; }

var token = Environment.GetEnvironmentVariable("CONNECT_TOKEN");
var calendar = Opt("calendar");
var baseUrl = (Opt("base") ?? "http://localhost:3000/api").TrimEnd('/');
if (string.IsNullOrEmpty(token)) return Die("Set CONNECT_TOKEN in the environment.");
if (calendar is null) return Die("--calendar=<calendarId> is required.");
if (!Regex.IsMatch(baseUrl, @"^https?://(localhost|127\.0\.0\.1)(:\d+)?(/|$)")) return Die($"Refusing {baseUrl}: only localhost.");

var client = new MobiscrollConnectClient(
    new MobiscrollConnectConfig { ClientId = "imp13", ClientSecret = "imp13", RedirectUri = "http://localhost/cb" },
    baseUrl: baseUrl + "/");
client.SetCredentials(new TokenResponse { AccessToken = token, TokenType = "Bearer", ExpiresIn = 3600 });
var provider = Provider.CalDav;

var title = "zz-sdk-dotnet " + Convert.ToString(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), 16);
var start = new DateTime(2027, 3, 1, 10, 0, 0, DateTimeKind.Utc);
var end = new DateTime(2027, 3, 1, 11, 0, 0, DateTimeKind.Utc);
var winStart = new DateTime(2027, 2, 20, 0, 0, 0, DateTimeKind.Utc);
var winEnd = new DateTime(2027, 5, 1, 0, 0, 0, DateTimeKind.Utc);
var fails = 0;

static string? Blank(string? v) => string.IsNullOrEmpty(v) ? null : v;
static string Iso(DateTime t) => t.ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ");

Dictionary<string, string?>? Snap(CalendarEvent? e)
{
    if (e is null) return null;
    string? custom = e.Custom is { Count: > 0 }
        ? "{" + string.Join(",", e.Custom.OrderBy(p => p.Key, StringComparer.Ordinal).Select(p => $"\"{p.Key}\":{p.Value.GetRawText()}")) + "}"
        : null;
    string? conf = Blank(e.Conference);
    if (conf is null && e.ConferenceData is not null && e.ConferenceData.TryGetValue("url", out var u) && u.ValueKind == JsonValueKind.String)
        conf = Blank(u.GetString());
    return new()
    {
        ["title"] = Blank(e.Title), ["description"] = Blank(e.Description), ["location"] = Blank(e.Location),
        ["start"] = Iso(e.Start), ["end"] = Iso(e.End), ["custom"] = custom,
        ["availability"] = e.Availability, ["privacy"] = e.Privacy, ["status"] = e.Status, ["conference"] = conf,
    };
}

async Task<Dictionary<string, string?>?> Read(string id)
{
    var r = await client.Events.ListAsync(new EventListParams
    {
        Start = winStart, End = winEnd, CalendarIds = new() { ["caldav"] = new() { calendar! } },
        SingleEvents = false, PageSize = 100,
    });
    return Snap(r.Events.FirstOrDefault(e => e.Id == id));
}

void Check(string name, string? got, string? want)
{
    var ok = got == want;
    if (!ok) fails++;
    Console.WriteLine($"  {(ok ? "ok  " : "FAIL")} {name,-14} {got ?? "-"}{(ok ? "" : $"   (expected {want ?? "-"})")}");
}

string? id = null;
try
{
    var created = await client.Events.CreateAsync(new EventCreateData
    {
        Provider = provider, CalendarId = calendar, Title = title, Description = "zz description", Location = "zz location",
        Start = start, End = end, Custom = new() { ["k1"] = "one", ["k2"] = "two" },
        Availability = "free", Privacy = "private", Status = "tentative", Conference = "https://example.com/zz-conn-meeting",
    });
    id = created.Id;
    var before = (await Read(id))!;
    Console.WriteLine($"created {id}");

    Console.WriteLine("\nupdate with a new title (Start and End carry the values to keep): every other field keeps its value");
    await client.Events.UpdateAsync(new EventUpdateData { Provider = provider, CalendarId = calendar, EventId = id, Title = title + " renamed", Start = start, End = end });
    var kept = (await Read(id))!;
    Check("title", kept["title"], title + " renamed");
    foreach (var f in before.Keys.Where(k => k != "title")) Check(f, kept[f], before[f]);

    Console.WriteLine("\nupdate with Clear on title, description, location, attendees, custom, availability, privacy, status, conference");
    var update = new EventUpdateData { Provider = provider, CalendarId = calendar, EventId = id, Start = start, End = end };
    foreach (var f in new[] { EventField.Title, EventField.Description, EventField.Location, EventField.Attendees, EventField.Custom,
                              EventField.Availability, EventField.Privacy, EventField.Status, EventField.Conference })
        update.Clear.Add(f);
    await client.Events.UpdateAsync(update);
    var after = (await Read(id))!;
    Check("title", after["title"], null);
    Check("description", after["description"], null);
    Check("location", after["location"], null);
    Check("custom", after["custom"], null);
    Check("availability", after["availability"], "busy");
    Check("privacy", after["privacy"], "public");
    Check("status", after["status"], "confirmed");
    Check("conference", after["conference"], null);
    Check("start", after["start"], before["start"]);
    Check("end", after["end"], before["end"]);
}
catch (Exception e)
{
    fails++;
    Console.Error.WriteLine($"ERROR {e.GetType().Name} {e.Message}");
}
finally
{
    if (id is not null)
    {
        try { await client.Events.DeleteAsync(new EventDeleteParams { Provider = provider, CalendarId = calendar, EventId = id }); }
        catch (Exception e) { fails++; Console.Error.WriteLine($"cleanup failed: {e.Message}"); }
        string gone;
        try { gone = await Read(id) is null ? "gone" : "still there"; } catch { gone = "unreadable"; }
        Check("deleted", gone, "gone");
    }
}

Console.WriteLine(fails > 0 ? $"\n{fails} FAIL" : "\nall ok");
return fails > 0 ? 1 : 0;
