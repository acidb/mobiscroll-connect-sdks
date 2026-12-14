// BUG-62 (1.8.0) live check for the .NET SDK: an update that does not set Title, Start and End must leave them alone.
//
// Until 1.8.0 the SDK sent title "" and start/end 0001-01-01 for them, which wiped the title and moved the event to year 1
// (Google), because they are not nullable on the model. Now they are left out of the request while they hold their defaults.
//
// Drives a RUNNING Connect on localhost through the SDK, on a calendar you name (use a throwaway one):
//   1. Events.CreateAsync with title, description, location, start and end
//   2. Events.UpdateAsync with only Description set       -> title, start, end, location keep their value (OLD SDK: title wiped, start/end year 1)
//   3. Events.UpdateAsync with only Start set             -> title, end keep their value, start changes
//   4. Events.UpdateAsync with Title = "T2", Start, End   -> all three change (nothing regressed for a full update)
//   5. Events.DeleteAsync, then a read that must not find the event
// Each step is read back with Events.ListAsync. The event is deleted even when a check fails.
//
// Usage (.NET 8 SDK or later, from scripts/bug62-dotnet; DOTNET_ROLL_FORWARD=Major when only a newer runtime is installed):
//   CONNECT_TOKEN=<token> dotnet run -- --provider=google|microsoft|apple|caldav --calendar='<calendar id>' [--base=http://localhost:3000/api]
// The token is read from the environment, never printed or written. Hosts other than localhost are refused.
// Not checked here: the provider's own app (compare with its raw read-back).
using System.Text.RegularExpressions;
using Mobiscroll.Connect;
using Mobiscroll.Connect.Models;

string? Opt(string name) => args.FirstOrDefault(a => a.StartsWith($"--{name}="))?[(name.Length + 3)..];
int Die(string m) { Console.Error.WriteLine(m); return 2; }

var token = Environment.GetEnvironmentVariable("CONNECT_TOKEN");
var calendar = Opt("calendar");
var providerName = Opt("provider");
var baseUrl = (Opt("base") ?? "http://localhost:3000/api").TrimEnd('/');
if (string.IsNullOrEmpty(token)) return Die("Set CONNECT_TOKEN in the environment.");
if (calendar is null) return Die("--calendar=<calendarId> is required.");
if (providerName is not ("google" or "microsoft" or "apple" or "caldav")) return Die("--provider=google|microsoft|apple|caldav is required.");
if (!Regex.IsMatch(baseUrl, @"^https?://(localhost|127\.0\.0\.1)(:\d+)?(/|$)")) return Die($"Refusing {baseUrl}: only localhost.");

var client = new MobiscrollConnectClient(
    new MobiscrollConnectConfig { ClientId = "bug62", ClientSecret = "bug62", RedirectUri = "http://localhost/cb" },
    baseUrl: baseUrl + "/");
client.SetCredentials(new TokenResponse { AccessToken = token, TokenType = "Bearer", ExpiresIn = 3600 });
var provider = providerName switch { "google" => Provider.Google, "microsoft" => Provider.Microsoft, "apple" => Provider.Apple, _ => Provider.CalDav };

var title = "zz-bug62 " + Convert.ToString(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(), 16);
var start = new DateTime(2027, 3, 1, 10, 0, 0, DateTimeKind.Utc);
var end = new DateTime(2027, 3, 1, 11, 0, 0, DateTimeKind.Utc);
var start2 = new DateTime(2027, 3, 2, 10, 0, 0, DateTimeKind.Utc);
var end2 = new DateTime(2027, 3, 2, 11, 0, 0, DateTimeKind.Utc);
var winStart = new DateTime(2027, 2, 20, 0, 0, 0, DateTimeKind.Utc);
var winEnd = new DateTime(2027, 5, 1, 0, 0, 0, DateTimeKind.Utc);
var fails = 0;

static string Iso(DateTime t) => t.ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ");
static string? Blank(string? v) => string.IsNullOrEmpty(v) ? null : v;

async Task<Dictionary<string, string?>?> Read(string id)
{
    var r = await client.Events.ListAsync(new EventListParams
    {
        Start = winStart, End = winEnd, CalendarIds = new() { [providerName] = new() { calendar! } },
        SingleEvents = false, PageSize = 100,
    });
    var e = r.Events.FirstOrDefault(x => x.Id == id);
    return e is null ? null : new()
    {
        ["title"] = Blank(e.Title), ["description"] = Blank(e.Description), ["location"] = Blank(e.Location),
        ["start"] = Iso(e.Start), ["end"] = Iso(e.End),
    };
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
        Start = start, End = end,
    });
    id = created.Id;
    var before = (await Read(id))!;
    Console.WriteLine($"created {id}");

    Console.WriteLine("\nupdate with only Description set: title, start, end and location keep their value");
    await client.Events.UpdateAsync(new EventUpdateData { Provider = provider, CalendarId = calendar, EventId = id, Description = "zz changed" });
    var a = (await Read(id))!;
    Check("description", a["description"], "zz changed");
    foreach (var f in new[] { "title", "location", "start", "end" }) Check(f, a[f], before[f]);

    Console.WriteLine("\nupdate with only Start set: title and end keep their value, start changes");
    await client.Events.UpdateAsync(new EventUpdateData { Provider = provider, CalendarId = calendar, EventId = id, Start = start2 });
    var b = (await Read(id))!;
    Check("start", b["start"], Iso(start2));
    Check("title", b["title"], before["title"]);
    // A provider may move the end together with the start, so the end is only reported, not checked.
    Console.WriteLine($"  info end           {b["end"]}");

    Console.WriteLine("\nupdate with Title, Start and End set: all three change");
    await client.Events.UpdateAsync(new EventUpdateData { Provider = provider, CalendarId = calendar, EventId = id, Title = title + " T2", Start = start2, End = end2 });
    var c = (await Read(id))!;
    Check("title", c["title"], title + " T2");
    Check("start", c["start"], Iso(start2));
    Check("end", c["end"], Iso(end2));
    Check("description", c["description"], "zz changed");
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
