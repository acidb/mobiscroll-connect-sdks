# Changelog

All notable changes to the Mobiscroll Connect PHP SDK (Packagist: `mobiscroll/connect-php`) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this SDK's major.minor always matches the Connect API's (for example API 1.5.x → SDK 1.5.x): each release bumps only the patch, including releases with breaking changes. Patch numbers are independent per SDK, so this file covers the PHP SDK only.

## [Unreleased]

### Added

- <!-- Events --> [`events()->create()`](https://mobiscroll.com/docs/connect/integration/php-sdk#events-create) and [`events()->update()`](https://mobiscroll.com/docs/connect/integration/php-sdk#events-update) accept `weekStart` and `bySetPos` in `recurrence`, and `events()->update()` accepts `recurrence` set to `null`, which removes the rule of a series.
- <!-- Events --> Series masters returned by [`events()->list()`](https://mobiscroll.com/docs/connect/integration/php-sdk#events-list), `events()->create()`, `events()->update()` and [`webhooks()->verifyWebhook()`](https://mobiscroll.com/docs/connect/integration/php-sdk#webhooks-verify-webhook) have `recurrence`: the rule of the series, the occurrences that were deleted or changed, and whether the rule could be described in full.
- <!-- Events --> [`ValidationError`](https://mobiscroll.com/docs/connect/integration/php-sdk#error-handling) has `getReason()`, the error code of the API, which tells an invalid recurrence rule from one the calendar provider cannot store.

## [1.7.0] — 2026-11-24

### Added

- <!-- Events --> [`events()->list()`](https://mobiscroll.com/docs/connect/integration/php-sdk#events-list) accepts `eventIds`, which reads specific events by ID, and `includeCancelled`, which adds the deleted occurrences of a series. The result has an `info` entry with messages about providers that could not be read.
- <!-- Webhooks --> [`webhooks()->subscribeWebhook()`](https://mobiscroll.com/docs/connect/integration/php-sdk#webhooks-subscribe-webhook) accepts `singleEvents`, so a subscription can deliver one master event per changed Google series instead of every occurrence. A subscription created without it follows the application's delivery mode.

## [1.6.1] — 2026-11-11

### Fixed

- We added the missing `auth()->revoke(?string $token = null)` for `POST /api/oauth/revoke`: it revokes the user's Connect access and refresh tokens.
- We fixed `generateAuthUrl()` not accepting `theme`. It now accepts `'light'`, `'dark'` or `'auto'`, which sets the color scheme of the Connect pages.
- We added the missing `account` (the connected account the calendar belongs to) and `readOnly` (`true` when the connection cannot write to it) to `Calendar` objects.
- `verifyWebhook()` accepts deliveries whose events include a conference: `$conference` is the join URL of the delivered `conference` object, and `$conferenceData` is the delivery's `conferenceData`, or one built from that object when the delivery has none. It rejected the whole delivery with reason `invalid_payload`, because a delivery carries `conference` as an object.
- `events()->create()` and `events()->update()` now return the written event. They threw `ServerError` on every successful write, because they expected the event inside an `event` field.
- The default `scope` of `generateAuthUrl()` is now `'read-write'`. It was `'calendar'`, which is not a Connect scope; Connect treated it as `read-write`, so the authorization behaves the same.

## [1.6.0] — 2026-10-08

### Added

- `webhooks()->verifyWebhook()` checks a delivery's Ed25519 signature and timestamp and returns the parsed `WebhookDelivery`, or throws `WebhookVerificationError`. It fetches and caches the public keys from `/.well-known/webhook-keys` and re-fetches them once before rejecting, so key rotations need no action.
- `webhookKeyCache` client option: a PSR-16 cache that shares the fetched keys across PHP-FPM requests and workers.
- `webhookPublicKey` client option: a pinned key, used only when the keys endpoint cannot be reached.
- `WebhookVerifier::verifyWebhookSignature()` for verifying against keys you supply, with no fetching.
- Requires the `sodium` extension (bundled with PHP) and `psr/simple-cache`.

## [1.5.1] — 2026-09-22

### Changed

- Updated package metadata. No code or public API changes.

## [1.5.0] — 2026-09-21

### Added

- `Webhooks` resource with `subscribeWebhook()` and `unsubscribeWebhook()` for calendar change notifications.
- `syncState` on `ConnectedAccount`.

## [1.2.0] — 2026-08-27

### Added

- `description`, `conferenceData` and `lastModified` exposed on `CalendarEvent`.
- Granted OAuth scopes are reported on the connection status, and a missing scope now raises `CalendarPermissionError`.

## [1.1.1] — 2026-06-03

### Added

- Optional `lng` parameter on the authorization URL, for Connect's localized consent screens.

## [1.1.0] — 2026-05-18

### Removed

- `limit` field on `ConnectionStatusResponse`, for parity with the Node SDK.

## [1.0.1] — 2026-04-14

### Changed

- Method signatures aligned with the other Connect SDKs; test coverage extended.

## [1.0.0] — 2026-04-10

### Added

- Initial release: `Auth`, `Calendars` and `Events` resources over Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV.
- Automatic token refresh on 401 with an `onTokensRefreshed` callback.
- Typed exception hierarchy rooted at `MobiscrollConnectException`.

[1.5.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.5.1
[1.5.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.5.0
[1.2.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.2.0
[1.1.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.1.1
[1.1.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.1.0
[1.0.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.0.1
[1.0.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/php-v1.0.0
