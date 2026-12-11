# Changelog

All notable changes to the Mobiscroll Connect Java SDK (Maven Central: `com.mobiscroll:connect-sdk`) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this SDK's major.minor always matches the Connect API's (for example API 1.5.x → SDK 1.5.x): each release bumps only the patch, including releases with breaking changes. Patch numbers are independent per SDK, so this file covers the Java SDK only.

## [Unreleased]

## [1.8.0] — 2026-12-10

### Added

- <!-- Events --> [`events().create()`](https://mobiscroll.com/docs/connect/integration/java-sdk#events-create) and [`events().update()`](https://mobiscroll.com/docs/connect/integration/java-sdk#events-update) accept `weekStart` and `bySetPos` in `recurrence`.
- <!-- Events --> Series masters returned by [`events().list()`](https://mobiscroll.com/docs/connect/integration/java-sdk#events-list), `events().create()`, `events().update()` and [`webhooks().verifyWebhook()`](https://mobiscroll.com/docs/connect/integration/java-sdk#webhooks-verify-webhook) have `getRecurrence()`: the rule of the series, the occurrences that were deleted or changed, and whether the rule could be described in full.
- <!-- Events --> [`ValidationException`](https://mobiscroll.com/docs/connect/integration/java-sdk#error-handling) has `getReason()`, the error code of the API, which tells an invalid recurrence rule from one the calendar provider cannot store.
- <!-- Events --> [`events().update()`](https://mobiscroll.com/docs/connect/integration/java-sdk#events-update) accepts `clear()` on the `EventUpdateData` builder, which removes the values of the fields it lists.

## [1.7.0] — 2026-11-24

### Added

- <!-- Events --> [`events().list()`](https://mobiscroll.com/docs/connect/integration/java-sdk#events-list) accepts `eventIds`, which reads specific events by ID, and `includeCancelled`, which adds the deleted occurrences of a series. `EventsListResponse` has `getInfo()` with messages about providers that could not be read.
- <!-- Webhooks --> [`webhooks().subscribeWebhook()`](https://mobiscroll.com/docs/connect/integration/java-sdk#webhooks-subscribe-webhook) accepts `singleEvents` on `WebhookSubscribeParams`, so a subscription can deliver one master event per changed Google series instead of every occurrence. A subscription created without it follows the application's delivery mode.

## [1.6.1] — 2026-11-11

### Fixed

- We added the missing `auth().revoke()` and `auth().revoke(String token)` for `POST /api/oauth/revoke`: they revoke the user's Connect access and refresh tokens.
- We fixed `AuthUrlParams` not accepting a theme. `AuthUrlParams.builder().theme(...)` now accepts `"light"`, `"dark"` or `"auto"`, which sets the color scheme of the Connect pages.
- We added the missing `getAccount()` (the connected account the calendar belongs to) and `getReadOnly()` (`true` when the connection cannot write to it) to `Calendar` objects.
- We added the missing `conference(String)` (a meeting URL) and `conferenceData(EventConferenceData)` (`autoGenerate(true)` creates a meeting link) to the `EventCreateData` and `EventUpdateData` builders.
- `verifyWebhook()` accepts deliveries whose events include a conference: `getConference()` is the join URL of the delivered `conference` object, and `getConferenceData()` is the delivery's `conferenceData`, or one built from that object when the delivery has none. It rejected the whole delivery with reason `INVALID_PAYLOAD`, because a delivery carries `conference` as an object.
- A `provider` value this SDK version does not know, sent by a newer Connect, is read as `null` by `getProvider()`. It failed the whole `events().list()` response or `verifyWebhook()` delivery. `Provider.fromWire()` throws for it.

## [1.6.0] — 2026-10-08

### Added

- `webhooks().verifyWebhook()` checks a delivery's Ed25519 signature and timestamp and returns the parsed `WebhookDelivery`, or throws `WebhookVerificationException`. It fetches and caches the public keys from `/.well-known/webhook-keys` and re-fetches them once before rejecting, so key rotations need no action.
- `webhookPublicKey` config option: a pinned key, used only when the keys endpoint cannot be reached.
- `WebhookVerifier.verifyWebhookSignature()` for verifying against keys you supply, with no fetching.

### Changed

- **Requires Java 17** (was 11). Webhook verification uses the JDK's built-in Ed25519 support.

## [1.5.1] — 2026-09-22

### Changed

- Updated package metadata. No code or public API changes.

## [1.5.0] — 2026-09-21

### Added

- `Webhooks` resource with `subscribeWebhook()` and `unsubscribeWebhook()` for calendar change notifications.
- `syncState` on `ConnectedAccount`.

### Changed

- Upgraded `central-publishing-maven-plugin` to 0.11.0.

## [1.2.0] — 2026-08-27

### Added

- `description`, `conferenceData` and `lastModified` exposed on `CalendarEvent`.
- Granted OAuth scopes are reported on the connection status, and a missing scope now raises `CalendarPermissionException`.

## [1.1.0] — 2026-06-03

### Added

- Optional `lng` parameter on the authorization URL, for Connect's localized consent screens.

## [1.0.0] — 2026-05-20

### Added

- Initial release: `Auth`, `Calendars` and `Events` resources over Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV.
- Automatic token refresh on 401 with retry, and a typed exception hierarchy rooted at `MobiscrollConnectException`.
- Spring Boot reference application under `minimal-app/`.

[1.5.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/java-v1.5.1
[1.5.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/java-v1.5.0
[1.2.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/java-v1.2.0
[1.1.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/java-v1.1.0
[1.0.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/java-v1.0.0
