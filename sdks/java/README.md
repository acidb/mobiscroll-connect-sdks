# Mobiscroll Connect — Java SDK

Java client for [Mobiscroll Connect](https://mobiscroll.com/connect), the calendar connectivity layer for scheduling products — Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV through one API. Backend only — works with your own UI.

[![Maven Central](https://img.shields.io/maven-central/v/com.mobiscroll/connect-sdk?label=Maven%20Central)](https://central.sonatype.com/artifact/com.mobiscroll/connect-sdk)

**[Maven Central](https://central.sonatype.com/artifact/com.mobiscroll/connect-sdk)** · **[Documentation](https://mobiscroll.com/docs/connect/java-sdk)** · **[Changelog](https://github.com/acidb/mobiscroll-connect-sdks/blob/main/sdks/java/CHANGELOG.md)** · **[Source](https://github.com/acidb/mobiscroll-connect-sdks/tree/main/sdks/java)**

- **Coordinates:** `com.mobiscroll:connect-sdk`
- **Min Java:** 17
- **HTTP:** OkHttp 4
- **JSON:** Jackson

## Install

**Maven**

```xml
<dependency>
  <groupId>com.mobiscroll</groupId>
  <artifactId>connect-sdk</artifactId>
  <version>1.7.0</version>
</dependency>
```

**Gradle**

```kotlin
implementation("com.mobiscroll:connect-sdk:1.7.0")
```

## Quick start

```java
import com.mobiscroll.connect.MobiscrollConnectClient;
import com.mobiscroll.connect.Provider;
import com.mobiscroll.connect.models.AuthUrlParams;
import com.mobiscroll.connect.models.Calendar;
import com.mobiscroll.connect.models.EventCreateData;
import com.mobiscroll.connect.models.TokenResponse;
import java.time.OffsetDateTime;
import java.util.List;

MobiscrollConnectClient client = new MobiscrollConnectClient(
    System.getenv("MOBISCROLL_CLIENT_ID"),
    System.getenv("MOBISCROLL_CLIENT_SECRET"),
    "https://your-app.example/oauth/callback");

// 1. Send the user to the consent URL.
String authUrl = client.auth().generateAuthUrl(AuthUrlParams.builder()
    .userId("user-123")
    .providers(List.of(Provider.GOOGLE))
    .lng("es") // optional: Connect page language, see https://mobiscroll.com/docs/connect/localization#supported-languages
    .theme("dark") // optional: Connect page color scheme, "light" | "dark" | "auto"
    .build());

// 2. On the callback, exchange the code.
TokenResponse tokens = client.auth().getToken(callbackCode);
// (persist `tokens` server-side keyed by your user)

// 3. Use the resources.
List<Calendar> calendars = client.calendars().list();
client.events().create(EventCreateData.builder()
    .provider(Provider.GOOGLE)
    .calendarId(calendars.get(0).getId())
    .title("Standup")
    .start(OffsetDateTime.parse("2026-06-01T09:00:00Z"))
    .end(OffsetDateTime.parse("2026-06-01T09:30:00Z"))
    .build());
```

## List events

`singleEvents(true)` is the default and expands recurring events into occurrences; `false` returns the series masters. `includeCancelled(true)` also returns the deleted occurrences of series that still exist, as events with `status` `"cancelled"` (with `singleEvents(true)`, the default). `eventIds` returns only the given events: at most 40 ids per request, given per provider and calendar id, and not combinable with `calendarIds`. With `singleEvents(false)` each id returns the event itself, in the order of the ids, without a time window; with `singleEvents(true)` it returns what the list returns for that id between `start` and `end`. Ids that no longer exist are left out. `getInfo()`, when not `null`, maps a provider name to a message about a provider that could not be read, or about calendars no connected account can read.

```java
import com.mobiscroll.connect.models.EventListParams;
import com.mobiscroll.connect.models.EventsListResponse;
import java.util.Map;

EventsListResponse result = client.events().list(EventListParams.builder()
    .eventIds(Map.of(Provider.GOOGLE, Map.of("ana@example.com", List.of("abc123", "def456"))))
    .singleEvents(false)
    .build());
```

## Recurring events

Set `recurrence` (a `RecurrenceRule`) to create a series. Every field means what the same part of an RFC 5545 `RRULE` means, on every provider; `weekStart` and `bySetPos` are available, and `byDay` takes an ordinal in a monthly or yearly rule (`"2TU"`, `"-1FR"`).

```java
CalendarEvent series = client.events().create(EventCreateData.builder()
    .provider(Provider.GOOGLE)
    .calendarId("primary")
    .title("Review")
    .start(OffsetDateTime.parse("2027-03-09T10:00:00Z"))
    .end(OffsetDateTime.parse("2027-03-09T11:00:00Z"))
    // last weekday of the month
    .recurrence(RecurrenceRule.builder()
        .frequency("MONTHLY")
        .byDay(List.of("MO", "TU", "WE", "TH", "FR"))
        .bySetPos(List.of(-1))
        .build())
    .build());

System.out.println(series.getRecurrence().getExceptions()); // [] until an occurrence is deleted or changed
```

A series master (from `events().list()` with `singleEvents(false)`, `eventIds` with `singleEvents(false)`, `create()`, `update()` and webhook deliveries) has `getRecurrence()`, an `EventRecurrence` with two read-only values: `getExceptions()`, the original start of every deleted or changed occurrence (a `List<String>` such as `"20270427T080000Z"`, not parsed, empty when there are none), and `isLossy()`, `true` when the rule has a part no field describes. `getFrequency()` is `null` for a rule repeating more often than daily. Occurrences and single events have no recurrence (`getRecurrence()` is `null`); an occurrence's `getRecurringEventId()` names the series.

On `events().update()`, `recurrence` replaces the whole rule, leaving it unset keeps it, and `removeRecurrence()` removes it (the series becomes a single event); the request then has `"recurrence":null`. `removeRecurrence()` together with a `recurrence` makes `build()` throw a `ValidationException` and sends no request. `series.getRecurrence().toRule()` returns the rule part of a returned `EventRecurrence` as a `RecurrenceRule`, to send it back. `updateMode("following")` on an occurrence (with `recurringEventId`) splits the series and returns the new series, with a new ID.

```java
client.events().update(EventUpdateData.builder()
    .provider(Provider.GOOGLE)
    .calendarId("primary")
    .eventId(series.getId())
    .removeRecurrence()
    .build());
```

A rule that breaks RFC 5545, or that the calendar provider cannot store exactly, throws a `ValidationException` whose `getReason()` is `"recurrence_invalid"` or `"recurrence_unsupported"`.

## Disconnect and revoke

```java
// Disconnect one account (its `id` from getConnectionStatus()), or every account of a provider.
// This stops the account's webhook subscriptions and deletes its provider credentials;
// it does not revoke the user's Connect tokens.
client.auth().disconnect(DisconnectParams.builder()
    .provider(Provider.GOOGLE).account("user@gmail.com").build());
client.auth().disconnect(DisconnectParams.builder().provider(Provider.MICROSOFT).build());
```

`revoke()` revokes the whole grant: every Connect access and refresh token of the user. It does not disconnect calendar accounts or stop webhooks, so to remove a user entirely, disconnect each provider first (that needs a valid access token), then revoke.

```java
client.auth().revoke();                   // stored refresh token, else access token; clears the stored credentials
client.auth().revoke(storedRefreshToken); // a token you pass; stored credentials are kept
```

It returns a `RevokeResponse` with `isSuccess() == true` for any token, including an unknown or already revoked one. With no argument and no stored credentials it throws `ValidationException` without making a request.

## Webhooks

Subscribe to change notifications for a calendar, and unsubscribe when you're done. Pass the calendar's real ID from `calendars().list()`; an alias such as `primary` creates a duplicate subscription. A `channelId` you supply that another user already holds is rejected with a `MobiscrollConnectException` (HTTP 409).

```java
import com.mobiscroll.connect.models.WebhookSubscribeParams;
import com.mobiscroll.connect.models.WebhookSubscribeResponse;
import com.mobiscroll.connect.models.WebhookUnsubscribeParams;

WebhookSubscribeResponse subscription = client.webhooks().subscribeWebhook(WebhookSubscribeParams.builder()
    .provider(Provider.GOOGLE)
    .calendarId(calendars.get(0).getId())
    .build());
// persist subscription.getChannelId() / subscription.getSubscription().getResourceId()
// so you can unsubscribe later. Connect replaces the channel ID when it renews a subscription,
// so use the current one from the latest delivery's getMetadata().getChannelId().

client.webhooks().unsubscribeWebhook(WebhookUnsubscribeParams.builder()
    .provider(Provider.GOOGLE)
    .channelId(subscription.getChannelId())
    .resourceId(subscription.getSubscription().getResourceId())
    .build());
```

`singleEvents(false)` creates the channel in series mode: a changed recurring series is delivered as its master event, followed by its edited occurrences, instead of every occurrence. `true` delivers every occurrence on a Google calendar; Outlook, iCloud and CalDAV deliver the series master only. When omitted, the channel keeps the mode of the subscription it replaces, otherwise the application's setting applies. `subscription.getSingleEvents()` is the mode the channel was created with, or `null` when the response does not carry it.

```java
WebhookSubscribeResponse seriesMode = client.webhooks().subscribeWebhook(WebhookSubscribeParams.builder()
    .provider(Provider.GOOGLE)
    .calendarId("work@company.com")
    .singleEvents(false)
    .build());
```

### Verify webhook deliveries

Every delivery to your webhook URL is signed. `verifyWebhook()` checks the signature and the timestamp, then returns the parsed `WebhookDelivery`, or throws `WebhookVerificationException`. Pass the **raw** request body: binding the body to a parsed object first changes the bytes and every check fails. Header names are matched case-insensitively; both `Map<String, String>` and `Map<String, List<String>>` work.

```java
import com.mobiscroll.connect.exceptions.WebhookVerificationException;
import com.mobiscroll.connect.models.WebhookDelivery;

@PostMapping("/webhooks/mobiscroll")
ResponseEntity<Void> webhook(@RequestBody byte[] body, @RequestHeader Map<String, String> headers) {
    WebhookDelivery delivery;
    try {
        delivery = client.webhooks().verifyWebhook(body, headers);
    } catch (WebhookVerificationException e) {
        // 503 lets Connect retry when the keys could not be loaded; 401 is final.
        boolean noKeys = e.getReason() == WebhookVerificationException.Reason.NO_PUBLIC_KEYS;
        return ResponseEntity.status(noKeys ? 503 : 401).build();
    }
    handleDelivery(delivery);
    return ResponseEntity.noContent().build();
}
```

Each event is a `WebhookEvent`, which is a `CalendarEvent` plus `getChangeType()`. A delivery carries `conference` as an object (`url`, `provider`, `meetingProvider`, `data`); `verifyWebhook()` converts it to the shape the events endpoints return: `getConference()` is the join URL string (`null` when the object has no non-empty `url`) and `getConferenceData()` is the REST shape (`provider`, `autoGenerate` when boolean, and the keys of `data` at the top level; `null` when empty). Deliveries from Connect 1.6.1 on carry `conferenceData` themselves, with `url` and `original`, and the SDK keeps it; for an earlier delivery the SDK builds it from the `conference` object, without `url` and `original`. A `conference` that is neither a string, an object nor `null` fails with `INVALID_PAYLOAD`. A series master has `getRecurrence()`, as in `events().list()`; a deleted master has none (`null`).

The public keys are fetched from `https://connect.mobiscroll.com/.well-known/webhook-keys` on the first delivery and cached for the whole process (shared by every client instance) as the endpoint's `Cache-Control` allows. If no signature matches, the keys are fetched again (at most once a minute) before the delivery is rejected, so key rotations need no action on your side. `verifyWebhook()` blocks while the keys are fetched.

If your handler cannot make outbound requests, pin the key. `webhookPublicKey` is used only when the keys endpoint cannot be reached; it stops working when Mobiscroll retires that key, so you must replace it on every rotation.

```java
MobiscrollConnectClient client = new MobiscrollConnectClient(
    MobiscrollConnectConfig.builder()
        .clientId(clientId)
        .clientSecret(clientSecret)
        .redirectUri(redirectUri)
        .webhookPublicKey(System.getenv("MOBISCROLL_WEBHOOK_PUBLIC_KEY")) // whpk_...
        .build());
```

To check against keys you supply, with no fetching, call `WebhookVerifier.verifyWebhookSignature(rawBody, headers, List.of("whpk_..."))`. It throws `WebhookVerificationException` and returns nothing. See [Verifying deliveries](https://mobiscroll.com/docs/connect/api/webhooks#verifying-deliveries).

## Configuration

For a custom base URL, HTTP timeout, OkHttp client, or a token-refresh callback for persistence, use the builder:

```java
MobiscrollConnectClient client = new MobiscrollConnectClient(
    MobiscrollConnectConfig.builder()
        .clientId(clientId)
        .clientSecret(clientSecret)
        .redirectUri(redirectUri)
        .baseUrl("https://connect.mobiscroll.com/api")
        .timeout(Duration.ofSeconds(60))
        .onTokensRefreshed(newTokens -> {
            // Persist newTokens.getAccessToken() / getRefreshToken() to your store.
        })
        .build());
```

## Token refresh

When a request returns `401 Unauthorized` and a refresh token is available, the SDK exchanges it for a new access token and retries the request. Persist the new tokens in the `onTokensRefreshed` callback shown above. If the refresh itself fails, the SDK throws `AuthenticationException` and the user must re-authorize.

**Running more than one instance.** Concurrent calls on the same client share a single refresh attempt. The SDK does not coordinate across processes — separate containers, cluster workers or serverless invocations each refresh from the tokens they hold in memory. Connect accepts concurrent refreshes of the same token, but refreshing with a copy that is two or more refreshes out of date revokes the user's authorization. Persist refreshed tokens to storage every instance reads, and call `client.setCredentials(tokens)` with the current tokens when a process starts a job or handles a request. See [Refreshing from several instances](https://mobiscroll.com/docs/connect/api/oauth#concurrent-refresh).

## Error handling

The SDK throws typed exceptions, all extending `com.mobiscroll.connect.exceptions.MobiscrollConnectException`:

| HTTP | Exception | Extra |
|---|---|---|
| 401 / 403 | `AuthenticationException` | — (after refresh+retry has been exhausted) |
| 404 | `NotFoundException` | — |
| 400 / 422 | `ValidationException` | `getDetails()` (`JsonNode`), `getReason()` (`String`) |
| 429 | `RateLimitException` | `getRetryAfter()` (`Integer`, seconds) |
| 5xx | `ServerException` | `getStatusCode()` |
| Transport (timeout / DNS / reset) | `NetworkException` | wraps cause |
| Webhook delivery fails `verifyWebhook()` | `WebhookVerificationException` | `getReason()` |

`ValidationException.getReason()` is the API's error code when the response has one, such as `"recurrence_invalid"` or `"recurrence_unsupported"`, and `null` otherwise.

## Minimal app

A runnable Spring Boot demo lives under [`minimal-app/`](minimal-app/):

```bash
cd minimal-app
MOBISCROLL_CLIENT_ID=... MOBISCROLL_CLIENT_SECRET=... \
MOBISCROLL_REDIRECT_URI=http://localhost:8080/oauth/callback \
mvn spring-boot:run
```

Then open <http://localhost:8080>.

## License

[MIT](../../LICENSE)
