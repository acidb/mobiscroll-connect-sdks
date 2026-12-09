# Mobiscroll Connect .NET SDK

.NET client for [Mobiscroll Connect](https://mobiscroll.com/connect), the calendar connectivity layer for scheduling products — Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV through one async API. Backend only — works with your own UI.

[![NuGet](https://img.shields.io/nuget/v/Mobiscroll.Connect?label=NuGet)](https://www.nuget.org/packages/Mobiscroll.Connect)

**[NuGet](https://www.nuget.org/packages/Mobiscroll.Connect)** · **[Documentation](https://mobiscroll.com/docs/connect/dotnet-sdk)** · **[Changelog](https://github.com/acidb/mobiscroll-connect-sdks/blob/main/sdks/dotnet/CHANGELOG.md)** · **[Source](https://github.com/acidb/mobiscroll-connect-sdks/tree/main/sdks/dotnet)**

## Features

- **Multi-provider support**: Google Calendar, Microsoft Outlook, Apple Calendar, CalDAV
- **OAuth2 authentication**: Full authorization code flow with token exchange
- **Automatic token refresh**: Silently refreshes expired access tokens and retries the original request
- **Event management**: Create, read, update, and delete calendar events
- **Calendar operations**: List calendars from all connected providers
- **Webhooks**: Subscribe to and unsubscribe from calendar change notifications, and verify deliveries
- **Connection management**: Check provider connection status, disconnect accounts and revoke tokens
- **Typed exceptions**: Distinct error classes for authentication, validation, rate limiting, and more
- **ASP.NET Core integration**: First-class dependency injection support via `AddMobiscrollConnect()`
- **Async-first**: All API calls are `async`/`await` with `CancellationToken` support

## Requirements

- .NET 8 or higher

## Installation

```bash
dotnet add package Mobiscroll.Connect
```

## Setup

Create a Mobiscroll Connect application at the [Mobiscroll Connect dashboard](https://app.mobiscroll.com/connect) to obtain your **Client ID**, **Client Secret**, and configure your **Redirect URI**.

## Usage

### Initialize the Client

```csharp
using Mobiscroll.Connect;

var client = new MobiscrollConnectClient(
    clientId: "YOUR_CLIENT_ID",
    clientSecret: "YOUR_CLIENT_SECRET",
    redirectUri: "YOUR_REDIRECT_URI"
);
```

### ASP.NET Core / Dependency Injection

```csharp
// Program.cs
builder.Services.AddMobiscrollConnect(o =>
{
    o.ClientId     = builder.Configuration["Mobiscroll:ClientId"]!;
    o.ClientSecret = builder.Configuration["Mobiscroll:ClientSecret"]!;
    o.RedirectUri  = builder.Configuration["Mobiscroll:RedirectUri"]!;
});
```

Then inject `MobiscrollConnectClient` into controllers or minimal-API handlers as normal.

### Token Refresh

The SDK automatically refreshes expired access tokens. When a request returns `401 Unauthorized` and a refresh token is available, the SDK silently exchanges it for a new access token and retries the request.

Register a callback to persist the updated tokens — this is required so the new tokens survive future requests:

```csharp
client.OnTokensRefreshed(updatedTokens =>
{
    // Persist in your database or session store
    SaveTokensToDb(userId, updatedTokens);
});
```

If the refresh token is invalid or revoked, the SDK throws `AuthenticationException` and the user must re-authorize.

**Running more than one instance.** Concurrent calls on the same client wait for one shared refresh. The SDK does not coordinate across processes — separate containers, cluster workers or serverless invocations each refresh from the tokens they hold in memory. Connect accepts concurrent refreshes of the same token, but refreshing with a copy that is two or more refreshes out of date revokes the user's authorization. Persist refreshed tokens to storage every instance reads, and call `client.SetCredentials(...)` with the current tokens when a process starts a job or handles a request. See [Refreshing from several instances](https://mobiscroll.com/docs/connect/api/oauth#concurrent-refresh).

### OAuth2 Flow

#### Step 1: Generate the authorization URL

```csharp
string authUrl = client.Auth.GenerateAuthUrl(new AuthorizeParams
{
    UserId    = "your-app-user-id",
    // Optional:
    // Scope     = "read-write",
    // State     = "csrf-protection-value",
    // Providers = "google,microsoft",
    // Lng       = "es", // Connect page language, see https://mobiscroll.com/docs/connect/localization#supported-languages
    // Theme     = "dark", // Connect page color scheme: "light", "dark" or "auto"
});

// Redirect the user to authUrl
return Redirect(authUrl);
```

#### Step 2: Handle the callback and exchange the code for tokens

```csharp
string? code = Request.Query["code"];

TokenResponse tokenResponse = await client.Auth.GetTokenAsync(code);

// Persist all token fields — you need the RefreshToken for auto-refresh
SaveTokensToDb(userId, tokenResponse);
```

#### Step 3: Restore credentials and make API calls

```csharp
TokenResponse saved = LoadTokensFromDb(userId);
client.SetCredentials(saved);

// The client is now authenticated — make API calls
IReadOnlyList<Calendar> calendars = await client.Calendars.ListAsync();
```

### Calendars

```csharp
IReadOnlyList<Calendar> calendars = await client.Calendars.ListAsync();

foreach (Calendar cal in calendars)
    Console.WriteLine($"[{cal.Provider}] {cal.Title} ({cal.Id})");
```

### Events

#### List events

```csharp
EventsListResponse response = await client.Events.ListAsync(new EventListParams
{
    Start    = new DateTime(2024, 1, 1, 0, 0, 0, DateTimeKind.Utc),
    End      = new DateTime(2024, 1, 31, 23, 59, 59, DateTimeKind.Utc),
    CalendarIds = new Dictionary<string, List<string>>
    {
        ["google"] = new() { "primary" },
    },
    PageSize = 50,
});

foreach (CalendarEvent e in response.Events)
    Console.WriteLine($"{e.Title}: {e.Start:g} – {e.End:g}");

// Load the next page
if (response.NextPageToken is not null)
{
    var next = await client.Events.ListAsync(new EventListParams
    {
        PageSize      = 50,
        NextPageToken = response.NextPageToken,
    });
}
```

`IncludeCancelled = true` also returns the deleted occurrences of series that still exist, as events with `Status = "cancelled"` (with `SingleEvents = true`, the default). `EventIds` returns only the given events: at most 40 IDs per request, given per provider and calendar ID, and not combinable with `CalendarIds`. With `SingleEvents = false` each ID returns the event itself, in the order of the IDs, without a time window; with `SingleEvents = true` it returns what the list returns for that ID between `Start` and `End`. IDs that no longer exist are left out. `response.Info`, when not `null`, maps a provider wire string to a message about a provider that could not be read, or about calendars no connected account can read.

```csharp
EventsListResponse response = await client.Events.ListAsync(new EventListParams
{
    EventIds = new Dictionary<string, Dictionary<string, List<string>>>
    {
        ["google"] = new() { ["ana@example.com"] = new() { "abc123", "def456" } },
    },
    SingleEvents = false,
});
```

#### Create an event

```csharp
CalendarEvent created = await client.Events.CreateAsync(new EventCreateData
{
    Provider    = Provider.Google,
    CalendarId  = "primary",
    Title       = "Team Meeting",
    Start       = new DateTime(2024, 6, 15, 10, 0, 0, DateTimeKind.Utc),
    End         = new DateTime(2024, 6, 15, 11, 0, 0, DateTimeKind.Utc),
    Description = "Quarterly review",
    Location    = "Conference Room A",
});

Console.WriteLine($"Created: {created.Id}");
```

#### Update an event

```csharp
CalendarEvent updated = await client.Events.UpdateAsync(new EventUpdateData
{
    Provider   = Provider.Google,
    CalendarId = "primary",
    EventId    = "event-id-to-update",
    Title      = "Team Meeting (Rescheduled)",
    Start      = new DateTime(2024, 6, 15, 14, 0, 0, DateTimeKind.Utc),
    End        = new DateTime(2024, 6, 15, 15, 0, 0, DateTimeKind.Utc),
});
```

#### Delete an event

```csharp
await client.Events.DeleteAsync(new EventDeleteParams
{
    Provider   = Provider.Google,
    CalendarId = "primary",
    EventId    = "event-id-to-delete",
});
```

#### Recurring events

Set `Recurrence` (a `RecurrenceRule`) to create a series. Every field means what the same part of an RFC 5545 `RRULE` means, on every provider; `WeekStart` and `BySetPos` are available, and `ByDay` takes an ordinal in a monthly or yearly rule (`"2TU"`, `"-1FR"`).

```csharp
CalendarEvent series = await client.Events.CreateAsync(new EventCreateData
{
    Provider   = Provider.Google,
    CalendarId = "primary",
    Title      = "Review",
    Start      = new DateTime(2027, 3, 9, 10, 0, 0, DateTimeKind.Utc),
    End        = new DateTime(2027, 3, 9, 11, 0, 0, DateTimeKind.Utc),
    // last weekday of the month
    Recurrence = new RecurrenceRule
    {
        Frequency = "MONTHLY",
        ByDay     = new() { "MO", "TU", "WE", "TH", "FR" },
        BySetPos  = new() { -1 },
    },
});

Console.WriteLine(string.Join(", ", series.Recurrence!.Exceptions)); // empty until an occurrence is deleted or changed
```

A series master (from `Events.ListAsync()` with `SingleEvents = false`, `EventIds` with `SingleEvents = false`, `CreateAsync()`, `UpdateAsync()` and webhook deliveries) has `Recurrence`, an `EventRecurrence` with two read-only values: `Exceptions`, the original start of every deleted or changed occurrence (a `List<string>` such as `"20270427T080000Z"`, not parsed, empty when there are none), and `Lossy`, `true` when the rule has a part no field describes. `Frequency` is `null` for a rule repeating more often than daily. Occurrences and single events have no recurrence (`Recurrence` is `null`); an occurrence's `RecurringEventId` names the series.

On `Events.UpdateAsync()`, `Recurrence` replaces the whole rule, leaving it `null` keeps it, and `RemoveRecurrence = true` removes it (the series becomes a single event); the request then has `"recurrence":null`. `RemoveRecurrence = true` together with a `Recurrence` makes `UpdateAsync()` throw a `ValidationException` and send no request. `series.Recurrence.ToRule()` returns the rule part of a returned `EventRecurrence` as a `RecurrenceRule`, to send it back; for a recurrence with `Frequency` `null` the rule's `Frequency` is `null` as well. `UpdateMode = "following"` on an occurrence (with `RecurringEventId`) splits the series and returns the new series, with a new ID.

```csharp
await client.Events.UpdateAsync(new EventUpdateData
{
    Provider         = Provider.Google,
    CalendarId       = "primary",
    EventId          = series.Id,
    RemoveRecurrence = true,
    // Title, Start and End are always sent, so pass the event's current values
    Title            = series.Title,
    Start            = series.Start,
    End              = series.End,
});
```

A rule that breaks RFC 5545, or that the calendar provider cannot store exactly, throws a `ValidationException` whose `Reason` is `"recurrence_invalid"` or `"recurrence_unsupported"`.

```csharp
// Update only this instance of a recurring event
await client.Events.UpdateAsync(new EventUpdateData
{
    Provider         = Provider.Google,
    CalendarId       = "primary",
    EventId          = "instance-id",
    RecurringEventId = "series-id",
    UpdateMode       = "this",
    Title            = "One-off title change",
});

// Delete this and all following instances
await client.Events.DeleteAsync(new EventDeleteParams
{
    Provider         = Provider.Google,
    CalendarId       = "primary",
    EventId          = "instance-id",
    RecurringEventId = "series-id",
    DeleteMode       = "following",
});
```

### Webhooks

Pass the calendar's real ID from `Calendars.ListAsync()`; an alias such as `primary` creates a duplicate subscription. A `ChannelId` you supply that another user already holds is rejected with a `MobiscrollConnectException` (HTTP 409).

```csharp
// Subscribe to change notifications for a calendar
WebhookSubscribeResponse subscription = await client.Webhooks.SubscribeWebhookAsync(new WebhookSubscribeData
{
    Provider   = Provider.Google,
    CalendarId = "work@company.com",
});

Console.WriteLine($"Subscribed: {subscription.Subscription.ChannelId}");

// Unsubscribe later — resourceId is required by some providers (e.g. Google) to fully unsubscribe.
// Connect replaces the channel ID when it renews a subscription, so use the current one from the
// latest delivery's Metadata.ChannelId.
WebhookUnsubscribeResponse result = await client.Webhooks.UnsubscribeWebhookAsync(new WebhookUnsubscribeData
{
    Provider   = Provider.Google,
    ChannelId  = subscription.Subscription.ChannelId,
    ResourceId = subscription.Subscription.ResourceId,
});

// Success is still true even if the provider-side subscription had already expired;
// check Message for details in that case.
if (result.Success)
    Console.WriteLine("Unsubscribed successfully");
```

`SingleEvents = false` creates the channel in series mode: a changed recurring series is delivered as its master event, followed by its edited occurrences, instead of every occurrence. `true` delivers every occurrence on a Google calendar; Outlook, iCloud and CalDAV deliver the series master only. When omitted, the channel keeps the mode of the subscription it replaces, otherwise the application's setting applies. `subscription.SingleEvents` is the mode the channel was created with (`null` when the response does not carry it).

```csharp
WebhookSubscribeResponse seriesMode = await client.Webhooks.SubscribeWebhookAsync(new WebhookSubscribeData
{
    Provider     = Provider.Google,
    CalendarId   = "work@company.com",
    SingleEvents = false,
});
```

### Verify webhook deliveries

Every delivery to your webhook URL is signed. `VerifyWebhookAsync()` checks the signature and the timestamp, then returns the parsed `WebhookDelivery`, or throws `WebhookVerificationException`. Pass the **raw** request body: model binding or anything else that deserializes and re-serializes the JSON changes the bytes, and every check fails.

```csharp
using Mobiscroll.Connect.Exceptions;
using Mobiscroll.Connect.Models;

app.MapPost("/webhooks/mobiscroll", async (HttpRequest request, MobiscrollConnectClient client) =>
{
    using var body = new MemoryStream();
    await request.Body.CopyToAsync(body);

    WebhookDelivery delivery;
    try
    {
        delivery = await client.Webhooks.VerifyWebhookAsync(body.ToArray(), request.Headers);
    }
    catch (WebhookVerificationException e)
    {
        return e.Reason == WebhookVerificationReason.NoPublicKeys
            ? Results.StatusCode(503)
            : Results.Unauthorized();
    }

    await HandleDeliveryAsync(delivery);
    return Results.NoContent();
});
```

Each event is a `WebhookEvent`, which is a `CalendarEvent` plus `ChangeType`. A delivery carries `conference` as an object (`url`, `provider`, `meetingProvider`, `data`); `VerifyWebhookAsync` converts it to the shape `Events.ListAsync()` returns: `Conference` is the join URL string (`null` when the object has no non-empty `url`) and `ConferenceData` is the REST shape (`provider`, `autoGenerate` when boolean, and the keys of `data` at the top level; `null` when empty). Deliveries from Connect 1.6.1 on carry `conferenceData` themselves, with `url` and `original`, and the SDK keeps it; for an earlier delivery the SDK builds it from the `conference` object, without `url` and `original`. A `conference` that is neither a string, an object nor `null` fails with `InvalidPayload`. A series master has `Recurrence`, as in `Events.ListAsync()`; a deleted master has none (`null`).

The body can be a `byte[]`, `ReadOnlyMemory<byte>` or `string`. The headers can be ASP.NET Core's `IHeaderDictionary`, `HttpHeaders`, or any dictionary of header names to values; names are matched in any casing.

The public keys are fetched from `https://connect.mobiscroll.com/.well-known/webhook-keys` on the first delivery and cached for the whole process as the endpoint's `Cache-Control` allows. If no signature matches, the keys are fetched again (at most once a minute) before the delivery is rejected, so key rotations need no action on your side.

If your handler cannot make outbound requests, pin the key. `WebhookPublicKey` is used only when the keys endpoint cannot be reached; it stops working when Mobiscroll retires that key, so you must replace it on every rotation.

```csharp
builder.Services.AddMobiscrollConnect(options =>
{
    options.ClientId = builder.Configuration["Mobiscroll:ClientId"]!;
    options.ClientSecret = builder.Configuration["Mobiscroll:ClientSecret"]!;
    options.RedirectUri = builder.Configuration["Mobiscroll:RedirectUri"]!;
    options.WebhookPublicKey = builder.Configuration["Mobiscroll:WebhookPublicKey"]; // whpk_...
});
```

To check against keys you supply, with no fetching, call `WebhookVerifier.VerifyWebhookSignature(rawBody, headers, new[] { "whpk_..." })`. It throws `WebhookVerificationException` and returns nothing. See [Verifying deliveries](https://mobiscroll.com/docs/connect/api/webhooks#verifying-deliveries).

### Connection Management

```csharp
// Check which providers are connected
ConnectionStatusResponse status = await client.Auth.GetConnectionStatusAsync();

if (status.Connections.TryGetValue("google", out var googleAccounts))
    foreach (ConnectedAccount acct in googleAccounts)
    {
        Console.WriteLine($"Google: {acct.Display} ({acct.Id})");

        // Google's consent screen lets the user untick the calendar permission and still
        // finish signing in. Such an account is connected but lists no calendars.
        if (acct.CalendarPermissionGranted == false)
            Console.WriteLine($"  {acct.Id} must reconnect and allow calendar access");
    }

if (status.LimitReached)
    Console.WriteLine("Connection limit reached");

// Disconnect one account (its Id from GetConnectionStatusAsync), or every account of a provider
// when Account is null. This stops the account's webhook subscriptions and deletes its provider
// credentials; it does not revoke the user's Connect tokens.
DisconnectResponse result = await client.Auth.DisconnectAsync(new DisconnectParams
{
    Provider = Provider.Google,
    Account = "user@gmail.com",
});

if (result.Success)
    Console.WriteLine("Disconnected successfully");
```

### Revoke Tokens

`RevokeAsync()` revokes the whole grant: every Connect access and refresh token of the user. It does not disconnect calendar accounts or stop webhooks, so to remove a user entirely, disconnect each provider first (that needs a valid access token), then revoke.

```csharp
await client.Auth.RevokeAsync();                   // stored refresh token, else access token; clears the stored credentials
await client.Auth.RevokeAsync(storedRefreshToken); // a token you pass; stored credentials are kept
```

It returns `RevokeResponse { Success = true }` for any token, including an unknown or already revoked one. With no argument and no stored credentials it throws `ValidationException` without making a request.

## Error Handling

All SDK methods throw exceptions that extend `MobiscrollConnectException`:

| Exception                 | HTTP Status | Extra member          |
|---|---|---|
| `AuthenticationException` | 401, 403    | —                     |
| `ValidationException`     | 400, 422    | `Details` (`JsonElement?`), `Reason` (`string?`) |
| `NotFoundException`       | 404         | —                     |
| `RateLimitException`      | 429         | `RetryAfter` (`int?`) |
| `ServerException`         | 5xx         | `StatusCode` (`int`)  |
| `NetworkException`        | —           | —                     |
| `WebhookVerificationException` | — (from `VerifyWebhookAsync()`) | `Reason` (`WebhookVerificationReason`) |

`ValidationException.Reason` is the API's error code when the response has one, such as `"recurrence_invalid"` or `"recurrence_unsupported"`, and `null` otherwise.

```csharp
using Mobiscroll.Connect.Exceptions;

try
{
    var events = await client.Events.ListAsync();
}
catch (AuthenticationException)
{
    // Token expired and refresh failed — re-authorize the user
}
catch (ValidationException ex)
{
    var details = ex.Details; // field-level errors
    var reason = ex.Reason;   // for example "recurrence_invalid", or null
}
catch (NotFoundException)
{
    // Calendar or event not found
}
catch (RateLimitException ex)
{
    var retryAfter = ex.RetryAfter; // seconds
}
catch (ServerException ex)
{
    var status = ex.StatusCode; // 500, 502, 503, 504
}
catch (NetworkException)
{
    // Connection failed
}
catch (MobiscrollConnectException)
{
    // Catch-all
}
```

## Testing

```bash
# Build the solution
dotnet build

# Run all tests
dotnet test

# Run with coverage
dotnet test --collect:"XPlat Code Coverage"
```

## Project Structure

```
src/
└── Mobiscroll.Connect/
    ├── Exceptions/
    │   ├── MobiscrollConnectException.cs
    │   ├── AuthenticationException.cs
    │   ├── ValidationException.cs
    │   ├── NotFoundException.cs
    │   ├── RateLimitException.cs
    │   ├── ServerException.cs
    │   ├── NetworkException.cs
    │   └── WebhookVerificationException.cs
    ├── Models/
    │   ├── TokenResponse.cs
    │   ├── CalendarEvent.cs
    │   ├── EventsListResponse.cs
    │   ├── EventRecurrence.cs
    │   ├── Calendar.cs
    │   ├── ConnectionStatusResponse.cs
    │   ├── DisconnectResponse.cs
    │   ├── RevokeResponse.cs
    │   ├── AuthorizeParams.cs
    │   ├── EventListParams.cs
    │   ├── EventCreateData.cs
    │   ├── EventUpdateData.cs
    │   ├── EventDeleteParams.cs
    │   ├── DisconnectParams.cs
    │   ├── EventAttendee.cs
    │   ├── RecurrenceRule.cs
    │   ├── WebhookSubscribeData.cs
    │   ├── WebhookSubscribeResponse.cs
    │   ├── WebhookUnsubscribeData.cs
    │   ├── WebhookUnsubscribeResponse.cs
    │   └── WebhookDelivery.cs
    ├── Resources/
    │   ├── Auth.cs
    │   ├── Calendars.cs
    │   ├── Events.cs
    │   └── Webhooks.cs
    ├── ApiClient.cs
    ├── MobiscrollConnectClient.cs
    ├── MobiscrollConnectConfig.cs
    ├── Provider.cs
    └── WebhookVerifier.cs
tests/
└── Mobiscroll.Connect.Tests/
    ├── ApiClientTests.cs
    ├── AuthTests.cs
    ├── CalendarsTests.cs
    ├── EventsTests.cs
    ├── WebhooksTests.cs
    ├── WebhookVerifierTests.cs
    ├── WebhookVerificationTests.cs
    ├── ErrorMappingTests.cs
    ├── RecurrenceTests.cs
    ├── RecurrenceCompatTests.cs
    └── SerializationTests.cs
samples/
└── MinimalApp/
    └── Program.cs
```

## License

[MIT](https://github.com/acidb/mobiscroll-connect-sdks/blob/main/LICENSE)
