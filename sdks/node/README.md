# @mobiscroll/connect-sdk

Node.js client for [Mobiscroll Connect](https://mobiscroll.com/connect), the calendar connectivity layer for scheduling products — Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV through one API. Backend only — works with your own UI.

[![npm](https://img.shields.io/npm/v/@mobiscroll/connect-sdk?label=npm)](https://www.npmjs.com/package/@mobiscroll/connect-sdk)

**[npm](https://www.npmjs.com/package/@mobiscroll/connect-sdk)** · **[Documentation](https://mobiscroll.com/docs/connect/node-sdk)** · **[Changelog](https://github.com/acidb/mobiscroll-connect-sdks/blob/main/sdks/node/CHANGELOG.md)** · **[Source](https://github.com/acidb/mobiscroll-connect-sdks/tree/main/sdks/node)**

`@mobiscroll/connect-sdk` provides a typed client for:

- OAuth authorization and token exchange
- Listing connected calendars
- Listing, creating, updating, and deleting calendar events
- Subscribing to and unsubscribing from calendar webhook notifications, and verifying their signatures
- Working with Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV

## Installation

```bash
npm install @mobiscroll/connect-sdk
```

or

```bash
yarn add @mobiscroll/connect-sdk
```

## Requirements

- Node.js 20+

## Quick start

```ts
import { MobiscrollConnectClient } from '@mobiscroll/connect-sdk';

const client = new MobiscrollConnectClient({
	clientId: process.env.MOBISCROLL_CLIENT_ID!,
	clientSecret: process.env.MOBISCROLL_CLIENT_SECRET!,
	redirectUri: process.env.MOBISCROLL_REDIRECT_URI!,
});
```

## Authentication flow

### 1) Generate authorization URL

```ts
const url = client.auth.generateAuthUrl({
	userId: 'user-123',
	state: 'optional-state',
	scope: 'read-write',
	providers: 'google,microsoft,apple,caldav',
	lng: 'es', // optional: Connect page language, see https://mobiscroll.com/docs/connect/localization#supported-languages
	theme: 'dark', // optional: Connect page color scheme, 'light' | 'dark' | 'auto'
});

// Redirect the user to `url`
```

### 2) Exchange authorization code for tokens

```ts
const tokens = await client.auth.getToken(codeFromCallback);
client.setCredentials(tokens);
```

### 3) Listen for automatic token refresh updates

```ts
client.on('tokens', (updatedTokens) => {
	// Persist updated tokens in your storage
	console.log(updatedTokens);
});
```

**Running more than one instance.** Concurrent calls on the same client that hit an expired token share one in-flight refresh. The SDK does not coordinate across processes — separate containers, cluster workers or serverless invocations each refresh from the tokens they hold in memory. Connect accepts concurrent refreshes of the same token, but refreshing with a copy that is two or more refreshes out of date revokes the user's authorization. Persist refreshed tokens to storage every instance reads, and call `client.setCredentials(tokens)` with the current tokens when a process starts a job or handles a request. See [Refreshing from several instances](https://mobiscroll.com/docs/connect/api/oauth#concurrent-refresh).

## API usage

### List calendars

```ts
const calendars = await client.calendars.list();
```

### List events

```ts
const result = await client.events.list({
	start: new Date(),
	end: new Date(Date.now() + 7 * 24 * 60 * 60 * 1000),
	pageSize: 50,
});

console.log(result.events);
```

`includeCancelled: true` also returns the deleted occurrences of series that still exist, as events with `status: 'cancelled'` (with `singleEvents: true`, the default). `eventIds` returns only the given events: at most 40 ids per request, given per provider and calendar id, and not combinable with `calendarIds`. With `singleEvents: false` each id returns the event itself, in the order of the ids, without a time window; with `singleEvents: true` it returns what the list returns for that id between `start` and `end`. Ids that no longer exist are left out. `result.info`, when present, maps a provider name to a message about a provider that could not be read, or about calendars no connected account can read.

```ts
const result = await client.events.list({
	eventIds: { google: { 'ana@example.com': ['abc123', 'def456'] } },
	singleEvents: false,
});
```

### Create event

```ts
const created = await client.events.create({
	provider: 'google',
	calendarId: 'primary',
	title: 'Team sync',
	start: new Date('2026-03-20T09:00:00Z'),
	end: new Date('2026-03-20T09:30:00Z'),
});
```

### Update event

```ts
const updated = await client.events.update({
	provider: 'google',
	eventId: created.id,
	calendarId: created.calendarId,
	title: 'Team sync (updated)',
});
```

### Recurring events

Set `recurrence` to create a series. Every field means what the same part of an RFC 5545 `RRULE` means, on every provider; `weekStart` and `bySetPos` are available, and `byDay` takes an ordinal in a monthly or yearly rule (`2TU`, `-1FR`).

```ts
const series = await client.events.create({
	provider: 'google',
	calendarId: 'primary',
	title: 'Review',
	start: '2027-03-09T10:00:00Z',
	end: '2027-03-09T11:00:00Z',
	recurrence: { frequency: 'MONTHLY', byDay: ['MO', 'TU', 'WE', 'TH', 'FR'], bySetPos: [-1] }, // last weekday of the month
});

console.log(series.recurrence?.exceptions); // [] until an occurrence is deleted or changed
```

A series master (from `events.list({ singleEvents: false })`, `eventIds` with `singleEvents: false`, `create`, `update` and webhook deliveries) has `recurrence` with two read-only fields: `exceptions`, the original start of every deleted or changed occurrence, and `lossy`, `true` when the rule has a part no field describes. Occurrences have no `recurrence`; their `recurringEventId` names the series.

On `events.update()`, `recurrence` replaces the whole rule, leaving it out keeps the rule, and `null` removes it (the series becomes a single event). `updateMode: 'following'` on an occurrence splits the series and returns the new series, with a new ID.

```ts
await client.events.update({ provider: 'google', calendarId: 'primary', eventId: series.id, recurrence: null });
```

A rule that breaks RFC 5545, or that the calendar provider cannot store exactly, throws `ValidationError` with `reason` set to `recurrence_invalid` or `recurrence_unsupported`.

### Delete event

```ts
await client.events.delete({
	provider: 'google',
	calendarId: created.calendarId,
	eventId: created.id,
});
```

### Subscribe to webhook notifications

Pass the calendar's real id from `calendars.list()`; an alias such as `primary` creates a duplicate subscription. A `channelId` you supply that another user already holds is rejected with a `MobiscrollConnectError` (HTTP 409).

```ts
const subscription = await client.webhooks.subscribeWebhook({
	provider: 'google',
	calendarId: 'work@company.com',
});

console.log(subscription.channelId);
```

`singleEvents: false` creates the channel in series mode: a changed recurring series is delivered as its master event, followed by its edited occurrences, instead of every occurrence. `true` delivers every occurrence on a Google calendar; Outlook, iCloud and CalDAV deliver the series master only. When omitted, the channel keeps the mode of the subscription it replaces, otherwise the application's setting applies. `subscription.singleEvents` is the mode the channel was created with.

```ts
const subscription = await client.webhooks.subscribeWebhook({
	provider: 'google',
	calendarId: 'work@company.com',
	singleEvents: false,
});
```

### Unsubscribe from webhook notifications

Connect replaces the channel id when it renews a subscription, so use the current one from the latest delivery's `metadata.channelId`.

```ts
await client.webhooks.unsubscribeWebhook({
	provider: 'google',
	channelId: subscription.channelId,
	resourceId: subscription.subscription.resourceId,
});
```

### Verify webhook deliveries

Every delivery to your webhook URL is signed. `verifyWebhook()` checks the signature and the timestamp, then returns the parsed delivery, or throws `WebhookVerificationError`. Pass the **raw** request body: a JSON body parser that runs first changes the bytes and every check fails.

```ts
import express from 'express';
import { WebhookVerificationError } from '@mobiscroll/connect-sdk';

app.post('/webhooks/mobiscroll', express.raw({ type: 'application/json' }), async (req, res) => {
	let delivery;
	try {
		delivery = await client.webhooks.verifyWebhook(req.body, req.headers);
	} catch (error) {
		if (error instanceof WebhookVerificationError) {
			// 503 lets Connect retry when the keys could not be loaded; 401 is final.
			return res.sendStatus(error.reason === 'no_public_keys' ? 503 : 401);
		}
		throw error;
	}
	res.sendStatus(204);
	handleDelivery(delivery);
});
```

Each event's `start` and `end` are ISO 8601 strings. `conference` is exactly what the delivery carried: a `WebhookConference` object with `url`, `provider`, `meetingProvider` and `data`, not the join-URL string `events.list()` returns; it is `undefined` when the delivery omits it. `conferenceData` is the delivery's `conferenceData` (Connect 1.6.1 and later), the same object `events.list()` returns, passed through unchanged. A series master in a delivery has `recurrence`, as in `events.list()`; a deleted master has none.

The public keys are fetched from `https://connect.mobiscroll.com/.well-known/webhook-keys` on the first delivery and cached for the whole process as the endpoint's `Cache-Control` allows. If no signature matches, the keys are fetched again (at most once a minute) before the delivery is rejected, so key rotations need no action on your side.

If your handler cannot make outbound requests, pin the key. `webhookPublicKey` is used only when the keys endpoint cannot be reached; it stops working when Mobiscroll retires that key, so you must replace it on every rotation.

```ts
const client = new MobiscrollConnectClient({
	clientId: process.env.MOBISCROLL_CLIENT_ID!,
	clientSecret: process.env.MOBISCROLL_CLIENT_SECRET!,
	redirectUri: process.env.MOBISCROLL_REDIRECT_URI!,
	webhookPublicKey: process.env.MOBISCROLL_WEBHOOK_PUBLIC_KEY, // whpk_...
});
```

To check against keys you supply, with no fetching, call `verifyWebhookSignature(rawBody, headers, ['whpk_...'])`. It throws `WebhookVerificationError` and returns nothing. See [Verifying deliveries](https://mobiscroll.com/docs/connect/api/webhooks#verifying-deliveries).

## Connection management

```ts
const status = await client.auth.getConnectionStatus();
console.log(status.connections);

// An account can connect without granting calendar access — Google's consent screen
// lets the user untick that permission. Such accounts list no calendars until the
// user reconnects and allows it.
const needsCalendarAccess = status.connections.google.filter((account) => account.calendarPermissionGranted === false);

// Disconnect one account (its `id` from getConnectionStatus), or every account of a provider.
// This stops the account's webhook subscriptions and deletes its provider credentials;
// it does not revoke the user's Connect tokens.
await client.auth.disconnect({ provider: 'google', account: 'user@gmail.com' });
await client.auth.disconnect({ provider: 'microsoft' });
```

### Revoke tokens

`revoke()` revokes the whole grant: every Connect access and refresh token of the user. It does not disconnect calendar accounts or stop webhooks, so to remove a user entirely, disconnect each provider first (that needs a valid access token), then revoke.

```ts
await client.auth.revoke(); // stored refresh token, else access token; clears the stored credentials
await client.auth.revoke(storedRefreshToken); // a token you pass; stored credentials are kept
```

It resolves to `{ success: true }` for any token, including an unknown or already revoked one. With no argument and no stored credentials it throws `ValidationError` without making a request.

## Error handling

The SDK exposes typed errors:

- `AuthenticationError`
- `ValidationError` (its `reason` is the API's error code when it sends one, such as `recurrence_invalid`)
- `NotFoundError`
- `RateLimitError`
- `ServerError`
- `NetworkError`
- `WebhookVerificationError` (from `verifyWebhook()`; its `reason` says why)
- `MobiscrollConnectError`

Example:

```ts
import { AuthenticationError, ValidationError } from '@mobiscroll/connect-sdk';

try {
	await client.events.list();
} catch (error) {
	if (error instanceof AuthenticationError) {
		// Handle auth failure
	} else if (error instanceof ValidationError) {
		// Handle invalid request data
	}
}
```

## Exports

The package exports:

- `MobiscrollConnectClient`
- `ApiClient`
- `verifyWebhookSignature`
- All public TypeScript types from `types.ts`

## Notes

The current client default base URL is:

`https://connect.mobiscroll.com/api`
