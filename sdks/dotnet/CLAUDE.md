# CLAUDE.md — Mobiscroll Connect .NET SDK

## AI Assistant Guidelines

Communication:

- Be extremely concise. Skip introductory and concluding fluff (e.g., "Here is the code," "I'd be happy to help"). Get straight to the answer.
- If a question is about code, provide the code block first, then explain the logic briefly afterward.
- Never hallucinate. If you don't know something or a library version is too new, say so immediately.
- Focus on architectural patterns, edge cases, and optimization. Do not explain basic programming concepts.

Coding Standards:

- Default to C# with modern async/await patterns and nullable reference types enabled.
- Favor modular, reusable code. All public types are sealed unless inheritance is explicitly needed.
- Include proper error handling and edge cases; do not just provide the "happy path."
- Keep logic decoupled from ASP.NET Core specifics where possible — DI wiring belongs in `DependencyInjection/`, not in core SDK classes.

Formatting:

- When modifying existing code, provide the entire method or class for easy copy-pasting. Never truncate code with comments like `// ... rest of code` unless the file is excessively long.
- XML doc comments (`/// <summary>`) on all public members. Do not add comments that restate what the code does.

## Project Overview

.NET 8 client library for the Mobiscroll Connect API. Enables calendar and event management across Google Calendar, Microsoft Outlook, Apple Calendar, and CalDAV through a single SDK.

- **NuGet package**: `Mobiscroll.Connect`
- **Namespace**: `Mobiscroll.Connect`
- **Entry point**: `src/Mobiscroll.Connect/MobiscrollConnectClient.cs`
- **HTTP client**: `System.Net.Http.HttpClient` (30-second timeout)
- **Target framework**: .NET 8.0
- **Test framework**: xUnit 2.x + Moq + coverlet

---

## Architecture

```
MobiscrollConnectClient        — public entry point; constructs ApiClient + resources; holds credentials
  ├── Auth: Auth               — GenerateAuthUrl, GetTokenAsync, GetConnectionStatusAsync, DisconnectAsync, RevokeAsync
  ├── Calendars: Calendars     — ListAsync()
  ├── Events: Events           — ListAsync(), CreateAsync(), UpdateAsync(), DeleteAsync()
  └── Webhooks: Webhooks       — SubscribeWebhookAsync(), UnsubscribeWebhookAsync(), VerifyWebhookAsync()

ApiClient                      — HttpClient wrapper; Bearer auth; 401 → token refresh → retry; error mapping
  └── SemaphoreSlim            — deduplicates concurrent 401-triggered refreshes via _inflightRefresh Task

MobiscrollConnectConfig        — sealed DTO: ClientId, ClientSecret, RedirectUri, WebhookPublicKey
WebhookVerifier (static)       — VerifyWebhookSignature: pure Ed25519 `v1a` check (NSec.Cryptography / libsodium)
WebhookKeyStore (internal)     — process-wide webhook key cache per keys URL
Provider (enum)                — Google, Microsoft, Apple, CalDav, Unknown (last, so the others keep their values); serialised via ProviderJsonConverter
QueryStringBuilder (internal)  — builds URL query strings; booleans → "true"/"false" strings
ServiceCollectionExtensions    — AddMobiscrollConnect() for ASP.NET Core DI
Models/                        — request/response DTOs (sealed records/classes)
Exceptions/                    — typed exception hierarchy rooted at MobiscrollConnectException
```

### Token refresh

`ApiClient` intercepts 401 responses. If a refresh token is stored and the request has not already been retried, `RefreshAccessTokenAsync()` acquires a `SemaphoreSlim` lock. Concurrent 401s share a single in-flight `_inflightRefresh` Task — parallel failures await the same promise rather than each triggering a separate POST. After refresh, `OnTokensRefreshed` is invoked so the caller can persist the new credentials. The original request is then retried once with the updated Bearer token. `postRaw` (used for token exchange itself) is excluded from the retry path.

### Error mapping

HTTP responses are mapped in `ApiClient` to typed exceptions:

| HTTP status | Exception class        | Extra member           |
| ----------- | ---------------------- | ---------------------- |
| 401 / 403   | `AuthenticationException` | —                   |
| 404         | `NotFoundException`    | —                      |
| 400 / 422   | `ValidationException`  | `Details` (`JsonElement?`), `Reason` (`string?`: the API's `code`, e.g. `recurrence_invalid`; only when a JSON string, else `null`; `Message` and `CodeString` (`VALIDATION_ERROR`) unchanged) |
| 429         | `RateLimitException`   | `RetryAfter` (int?)    |
| 5xx         | `ServerException`      | `StatusCode` (int)     |
| Timeout / connection | `NetworkException` | —               |

All exceptions extend `MobiscrollConnectException`.

### JSON serialisation

```csharp
static readonly JsonSerializerOptions JsonOptions = new()
{
    PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
    PropertyNameCaseInsensitive = true,
    DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull,
    Converters = { new ProviderJsonConverter() },
};
```

`ProviderJsonConverter` maps `Provider.Google ↔ "google"`, `Provider.Microsoft ↔ "microsoft"`, etc. It reads a value it does not know as `Provider.Unknown` (a newer Connect must not fail a whole response or delivery) and writes `Unknown` as `"unknown"`; the public `FromWireString` and `ToWireString` still throw for it. `CalendarEvent` and `Calendar` include an `Original` (`JsonElement`) field for unmapped provider-specific data.

---

## Essential Commands

```bash
dotnet build                                   # build solution
dotnet test                                    # run all tests
dotnet test --collect:"XPlat Code Coverage"    # with coverage
dotnet pack src/Mobiscroll.Connect             # produce .nupkg + .snupkg
dotnet add package Mobiscroll.Connect          # consume (in another project)
```

---

## File Map

| File | Purpose |
| ---- | ------- |
| `src/Mobiscroll.Connect/MobiscrollConnectClient.cs` | Public facade; constructs and wires all internals; `SetCredentials`, `OnTokensRefreshed` |
| `src/Mobiscroll.Connect/ApiClient.cs` | HTTP methods, Bearer auth, 401 retry, token refresh, error mapping |
| `src/Mobiscroll.Connect/MobiscrollConnectConfig.cs` | Immutable config DTO |
| `src/Mobiscroll.Connect/Provider.cs` | Provider enum + `ProviderJsonConverter` |
| `src/Mobiscroll.Connect/Resources/Auth.cs` | OAuth flow: GenerateAuthUrl, GetTokenAsync, GetConnectionStatusAsync, DisconnectAsync, RevokeAsync |
| `src/Mobiscroll.Connect/Resources/Calendars.cs` | ListAsync() |
| `src/Mobiscroll.Connect/Resources/Events.cs` | ListAsync, CreateAsync, UpdateAsync, DeleteAsync; ISO 8601 date formatting |
| `src/Mobiscroll.Connect/Resources/Webhooks.cs` | SubscribeWebhookAsync, UnsubscribeWebhookAsync, VerifyWebhookAsync (converts each event's `conference` object to `Conference` = url string and `ConferenceData` = REST shape before binding to `WebhookEvent : CalendarEvent`) |
| `src/Mobiscroll.Connect/WebhookVerifier.cs` | `WebhookVerifier.VerifyWebhookSignature` (pure Ed25519 `v1a` check) + `WebhookVerificationOptions` |
| `src/Mobiscroll.Connect/Internal/WebhookKeyStore.cs` | Process-wide webhook key cache (`Reset()` and `Clock` are test hooks) |
| `src/Mobiscroll.Connect/Models/` | Request/response DTOs (TokenResponse, CalendarEvent, EventCreateData, WebhookSubscribeData, etc.). `RecurrenceRule` is the input rule; `EventRecurrence` (`CalendarEvent.Recurrence`, series masters only; `Exceptions` strings, `Lossy`, `ToRule()` gives the rule back) is the response |
| `src/Mobiscroll.Connect/Exceptions/` | Exception hierarchy |
| `src/Mobiscroll.Connect/Internal/QueryStringBuilder.cs` | URL query string encoding; parity with Node/PHP wire format |
| `src/Mobiscroll.Connect/DependencyInjection/ServiceCollectionExtensions.cs` | `AddMobiscrollConnect()` for ASP.NET Core |
| `tests/Mobiscroll.Connect.Tests/ApiClientTests.cs` | Token refresh, 401 handling, constructor validation |
| `tests/Mobiscroll.Connect.Tests/AuthTests.cs` | OAuth flow tests |
| `tests/Mobiscroll.Connect.Tests/CalendarsTests.cs` | Calendar API tests |
| `tests/Mobiscroll.Connect.Tests/EventsTests.cs` | Event CRUD tests |
| `tests/Mobiscroll.Connect.Tests/WebhooksTests.cs` | Webhook subscribe/unsubscribe tests |
| `tests/Mobiscroll.Connect.Tests/WebhookVerifierTests.cs` | Shared signature vectors through `VerifyWebhookSignature` |
| `tests/Mobiscroll.Connect.Tests/WebhookVerificationTests.cs` | `VerifyWebhookAsync` key fetching, caching, rotation, pinned key |
| `tests/Mobiscroll.Connect.Tests/ErrorMappingTests.cs` | Exception type mapping |
| `tests/Mobiscroll.Connect.Tests/SerializationTests.cs` | JSON round-trip tests |
| `tests/Mobiscroll.Connect.Tests/RecurrenceTests.cs` | Rules to write, `EventRecurrence`, `Reason` |
| `tests/Mobiscroll.Connect.Tests/RecurrenceCompatTests.cs` | Golden 1.7.x JSON (`RecurrenceCompatCases` + `RecurrenceCompatGolden`) + old constructors (1.7.x identifiers only) |
| `tests/Mobiscroll.Connect.Tests/TestHelpers/FakeHttpMessageHandler.cs` | Queued-response HTTP handler; records requests for assertion |
| `tests/Mobiscroll.Connect.Tests/TestHelpers/ClientFactory.cs` | Builds test clients with FakeHttpMessageHandler and dummy config |
| `samples/MinimalApp/Program.cs` | Reference ASP.NET Core minimal API: full OAuth flow + CRUD demo |

---

## Coding Standards

- All public types are `sealed` unless inheritance is explicitly required.
- All public properties on DTOs/models are `public` and use init-only setters (`{ get; init; }`) or `required` where a value is mandatory.
- All async public methods accept a `CancellationToken cancellationToken = default` parameter and pass it through to `HttpClient` calls.
- `.ConfigureAwait(false)` on every `await` inside library code.
- `SemaphoreSlim` (not `lock`) for async-safe concurrency control.
- `JsonIgnoreCondition.WhenWritingNull` — never serialize `null` optional fields.
- Booleans in query strings are serialised as `"true"` / `"false"` strings via `QueryStringBuilder` — not `True`/`False` — to match the Node and PHP SDK wire format.
- XML doc comments (`/// <summary>`) on all public members. Do not comment internal or private methods unless the logic is genuinely non-obvious.
- No inline comments that restate what the code does.

---

## Testing Patterns

- `FakeHttpMessageHandler` queues pre-scripted `HttpResponseMessage` objects and records every outgoing request (method, URI, headers, body) for assertion.
- `ClientFactory` builds a `MobiscrollConnectClient` wired to a `FakeHttpMessageHandler` for every test — never make real HTTP calls in tests.
- Token refresh behaviour is tested in `ApiClientTests`: script a 401 followed by a valid token response, verify the retry fires and `OnTokensRefreshed` is invoked.
- `SerializationTests` verify JSON round-trips for models — use `System.Text.Json` directly, not the SDK's `JsonOptions`, so tests are independent of implementation internals.
- Do not use `Moq` for `HttpClient` — use `FakeHttpMessageHandler` instead; it gives full request inspection without the verbosity of mock setup.

---

## Key Invariants

- `_inflightRefresh` is set to `null` in a `finally` block — concurrent refresh calls share one in-flight Task, and the slot is always cleared.
- Token merge on refresh: new `AccessToken` replaces the old one; `RefreshToken` is preserved if the server does not issue a new one.
- `postRaw` never triggers the 401 retry — it is the token exchange path itself.
- `RevokeAsync` posts via `PostJsonNoRefreshAsync` (no Bearer, no 401 refresh) so it can never mint new tokens, and calls `ClearCredentials()` only when it revoked the stored token (no argument). It has no legacy-path fallback.
- `GetConnectionStatusAsync` and `DisconnectAsync` try `/oauth/*` first, then fall back to the legacy path without the `/oauth` prefix for older server deployments.
- `GenerateAuthUrl` builds the URL from `ApiClient.BaseAddress` — never a hardcoded string — so changing the base URL propagates automatically.
- `CLIENT_ID` header is sent alongside `Authorization: Basic` on token exchange requests (`GetTokenAsync` and `RefreshAccessTokenAsync`).
- **No breaking changes compared with 1.7.x, source and binary (hard rule for the 1.8.0 release).** Never change or remove a public type, constructor, method, property or default, and never add an optional parameter to an existing public constructor or method (callers compiled against 1.7.x would get `MissingMethodException`): add an overload and let the old one delegate, as `ValidationException(string, JsonElement? = null)` does to `ValidationException(string, JsonElement?, string?)`. New properties are additions. The JSON written for every 1.7.x input must stay byte-for-byte the same, property order included, with the SDK options and with default `JsonSerializerOptions`: the new properties carry `[JsonIgnore(Condition = WhenWritingNull)]` (so default options do not start writing `"bySetPos":null` or `"recurrence":null`), and `RecurrenceCompatTests` holds golden strings produced by the 1.7.x code. It uses only 1.7.x identifiers, so it must pass on the previous release too.
- `EventUpdateData` has no recurrence remove flag (other fields: `Clear`, a `[JsonIgnore]` list of `EventField`, 1.8.0, IMP-13; `Events.UpdateAsync` serializes to a `JsonObject` and sets each named field to `null` only when `Clear` is not empty, so the body of every other call is as in 1.7.x): the API treats `"recurrence":null` like an absent `recurrence` (it keeps the rule, decided 2026-12-10), and `ApiClient.JsonOptions` has no modifier for it; `Recurrence` is `null` by default and not written.
- `EventRecurrence`: `Exceptions` is an empty list when absent or `null` and stays the API's strings, `Frequency` is `null` for a rule below a day, `Lossy` is `false` when absent or `null`. `ToRule()` copies the lists and leaves out `Exceptions` and `Lossy`; with a `null` `Frequency` it gives a rule whose `Frequency` is `null` (not written, the API answers 400), never the `"DAILY"` default of `RecurrenceRule`.
- `dist/` / build output is never edited directly; `src/` is the source of truth.
- Webhook verification: the key cache is **per keys URL, process-wide** (customers often create a client per request), fetched lazily, refreshed per `Cache-Control`, re-fetched at most once a minute after a failed match, and keeps the last good keys when a fetch fails. The pinned `WebhookPublicKey` is used **only when no fetched keys exist** — merging it in would keep a retired (possibly compromised) key valid. The key fetch goes through the client's `HttpClient` as a plain request (no Bearer token, no refresh path) with a 10 s timeout, and is not cancelled by any one caller's token. Ed25519 comes from `NSec.Cryptography` pinned to `25.4.*` (last release supporting net8.0). Test vectors in `tests/Mobiscroll.Connect.Tests/Fixtures/webhook-vectors.json` come from the Connect server's signer and are shared by all seven SDKs.
- `Events.UpdateAsync` always serializes to a `JsonObject` and leaves `title` out when `Title` is empty and `start`/`end` out when they are `default(DateTime)` (BUG-62, 1.8.0): `Title`, `Start` and `End` are not nullable on `EventCreateData`, so 1.7.x sent `title:""` and `0001-01-01` and overwrote the event. A caller who wants an empty title uses `Clear`. `EventUpdateDefaultsTests` pins it; the request goldens `updateMin/sdk` and `updateWithRule/sdk` in `RecurrenceCompatTests` are the only 1.7.x bodies that changed (the object serialization goldens are unchanged).
