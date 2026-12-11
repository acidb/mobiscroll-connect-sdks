# Changelog

All notable changes to the Mobiscroll Connect Node.js SDK (npm: `@mobiscroll/connect-sdk`) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this SDK's major.minor always matches the Connect API's (for example API 1.5.x → SDK 1.5.x): each release bumps only the patch, including releases with breaking changes. Patch numbers are independent per SDK, so this file covers the Node.js SDK only.

## [Unreleased]

## [1.8.0] — 2026-12-10

### Added

- <!-- Events --> [`events.create()`](https://mobiscroll.com/docs/connect/integration/node-sdk#events-create) and [`events.update()`](https://mobiscroll.com/docs/connect/integration/node-sdk#events-update) accept `weekStart` and `bySetPos` in `recurrence`.
- <!-- Events --> Series masters returned by [`events.list()`](https://mobiscroll.com/docs/connect/integration/node-sdk#events-list), `events.create()`, `events.update()` and [`webhooks.verifyWebhook()`](https://mobiscroll.com/docs/connect/integration/node-sdk#webhooks-verify-webhook) have `recurrence`: the rule of the series, the occurrences that were deleted or changed, and whether the rule could be described in full.
- <!-- Events --> [`ValidationError`](https://mobiscroll.com/docs/connect/integration/node-sdk#error-handling) has `reason`, the error code of the API, which tells an invalid recurrence rule from one the calendar provider cannot store.
- <!-- Events --> [`events.update()`](https://mobiscroll.com/docs/connect/integration/node-sdk#events-update) accepts `null` for the fields whose values an update can remove.

## [1.7.1] — 2026-12-02

### Fixed

- <!-- OAuth --> We added the missing `mailbox_unavailable` value to the `syncState` type of [`auth.getConnectionStatus()`](https://mobiscroll.com/docs/connect/integration/node-sdk#auth-api). Connect API 1.7.1 reports it for a Microsoft account that signed in but has no mailbox, so it lists no calendars.

## [1.7.0] — 2026-11-24

### Added

- <!-- Events --> [`events.list()`](https://mobiscroll.com/docs/connect/integration/node-sdk#events-list) accepts `eventIds`, which reads specific events by ID, and `includeCancelled`, which adds the deleted occurrences of a series. `EventsListResponse` has an `info` field with messages about providers that could not be read.
- <!-- Webhooks --> [`webhooks.subscribeWebhook()`](https://mobiscroll.com/docs/connect/integration/node-sdk#webhooks-subscribe-webhook) accepts `singleEvents`, so a subscription can deliver one master event per changed Google series instead of every occurrence. A subscription created without it follows the application's delivery mode.

## [1.6.1] — 2026-11-11

### Fixed

- We added the missing `auth.revoke(token?)` for `POST /api/oauth/revoke`: it revokes the user's Connect access and refresh tokens.
- We fixed `generateAuthUrl()` not accepting `theme`. It now accepts `'light'`, `'dark'` or `'auto'`, which sets the color scheme of the Connect pages.
- We added the missing `url` and `original` to the `ConferenceData` type; the API returns both from 1.6.1.
- `WebhookEvent.conference` is typed `WebhookConference`, the object a `verifyWebhook()` delivery carries (`url`, `provider`, `meetingProvider`, `data`). It was typed `string`.
- `start` and `end` on `CalendarEvent` and `WebhookEvent` are typed `string`, the ISO 8601 strings the SDK returns from `events.list()`, `events.create()`, `events.update()` and `verifyWebhook()`. They were typed `Date`, so calling `Date` methods on them threw.
- `WebhookEvent.original` is typed optional: deleted Microsoft, Apple and CalDAV events in a `verifyWebhook()` delivery arrive without it.
- `WebhookEvent.lastModified` is typed as always present: every event in a `verifyWebhook()` delivery has it.
- The `EventCreateData` and `EventUpdateData` types were missing `conference` (a meeting URL) and `conferenceData`, so TypeScript rejected `{ autoGenerate: true }` in an object literal. The SDK already sent both fields at runtime.
- The `Calendar` type was missing `account` (the connected account the calendar belongs to) and `readOnly` (`true` when the connection cannot write to it). Both were already present at runtime.

## [1.6.0] — 2026-10-08

### Added

- `webhooks.verifyWebhook()` checks a delivery's Ed25519 signature and timestamp and returns the parsed `WebhookDelivery`, or throws `WebhookVerificationError`. It fetches and caches the public keys from `/.well-known/webhook-keys` and re-fetches them once before rejecting, so key rotations need no action.
- `webhookPublicKey` config option: a pinned key, used only when the keys endpoint cannot be reached.
- `verifyWebhookSignature()` for verifying against keys you supply, with no fetching.

## [1.5.1] — 2026-09-22

### Changed

- Updated package metadata. No code or public API changes.

## [1.5.0] — 2026-09-21

### Added

- `webhooks` resource with `subscribeWebhook()` and `unsubscribeWebhook()` for calendar change notifications.
- `syncState` on `ConnectedAccount`.

## [1.2.0] — 2026-08-27

### Added

- `description`, `conferenceData` and `lastModified` exposed on `CalendarEvent`.
- Granted OAuth scopes are reported on the connection status, and a missing scope now raises `CalendarPermissionError`.

## [1.1.0] — 2026-06-03

### Added

- Optional `lng` parameter on the authorization URL, for Connect's localized consent screens.

## [1.0.0] — 2026-04-22

### Added

- Initial release: `auth`, `calendars` and `events` resources over Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV.
- Automatic token refresh on 401 with concurrent-request deduplication, and a `tokens` event for persisting refreshed credentials.
- Typed error hierarchy rooted at `MobiscrollConnectError`.

[1.5.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/node-v1.5.1
[1.5.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/node-v1.5.0
[1.2.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/node-v1.2.0
[1.1.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/node-v1.1.0
[1.0.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/node-v1.0.0
