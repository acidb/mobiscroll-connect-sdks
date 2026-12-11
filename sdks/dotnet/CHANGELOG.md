# Changelog

All notable changes to the Mobiscroll Connect .NET SDK (NuGet: `Mobiscroll.Connect`) are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this SDK's major.minor always matches the Connect API's (for example API 1.5.x → SDK 1.5.x): each release bumps only the patch, including releases with breaking changes. Patch numbers are independent per SDK, so this file covers the .NET SDK only.

## [Unreleased]

## [1.8.0] — 2026-12-10

### Added

- <!-- Events --> [`Events.CreateAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#events-create) and [`Events.UpdateAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#events-update) accept `WeekStart` and `BySetPos` in `Recurrence`.
- <!-- Events --> Series masters returned by [`Events.ListAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#events-list), `Events.CreateAsync()`, `Events.UpdateAsync()` and [`Webhooks.VerifyWebhookAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#webhooks-verify-webhook) have `Recurrence`: the rule of the series, the occurrences that were deleted or changed, and whether the rule could be described in full.
- <!-- Events --> [`ValidationException`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#error-handling) has `Reason`, the error code of the API, which tells an invalid recurrence rule from one the calendar provider cannot store.
- <!-- Events --> [`Events.UpdateAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#events-update) accepts `Clear` in `EventUpdateData`, which removes the values of the fields it lists.

### Fixed

- <!-- Events --> We fixed [`Events.UpdateAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#events-update) overwriting the title with an empty one and the start and end with `0001-01-01` when the update did not set `Title`, `Start` and `End`. The event now keeps them.

## [1.7.0] — 2026-11-24

### Added

- <!-- Events --> [`Events.ListAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#events-list) accepts `EventIds`, which reads specific events by ID, and `IncludeCancelled`, which adds the deleted occurrences of a series. `EventsListResponse` has an `Info` property with messages about providers that could not be read.
- <!-- Webhooks --> [`Webhooks.SubscribeWebhookAsync()`](https://mobiscroll.com/docs/connect/integration/dotnet-sdk#webhooks-subscribe-webhook) accepts `SingleEvents`, so a subscription can deliver one master event per changed Google series instead of every occurrence. A subscription created without it follows the application's delivery mode.

## [1.6.1] — 2026-11-11

### Fixed

- We added the missing `Auth.RevokeAsync(token?)` for `POST /api/oauth/revoke`: it revokes the user's Connect access and refresh tokens.
- We fixed `AuthorizeParams` not accepting a theme. `AuthorizeParams.Theme` now accepts `"light"`, `"dark"` or `"auto"`, which sets the color scheme of the Connect pages.
- We added the missing `Account` (the connected account the calendar belongs to) and `ReadOnly` (`true` when the connection cannot write to it) to `Calendar` objects.
- We added the missing `Conference` (a meeting URL) and `ConferenceData` (an `EventConferenceData`; `AutoGenerate = true` creates a meeting link) to `EventCreateData` and `EventUpdateData`.
- `VerifyWebhookAsync()` accepts deliveries whose events include a conference: `Conference` is the join URL of the delivered `conference` object, and `ConferenceData` is the delivery's `conferenceData`, or one built from that object when the delivery has none. It rejected the whole delivery with reason `InvalidPayload`, because a delivery carries `conference` as an object.
- A `provider` value this SDK version does not know, sent by a newer Connect, is read as the new `Provider.Unknown`. It failed the whole `Events.ListAsync()` response or `VerifyWebhookAsync()` delivery.

## [1.6.0] — 2026-10-08

### Added

- `Webhooks.VerifyWebhookAsync()` checks a delivery's Ed25519 signature and timestamp and returns the parsed `WebhookDelivery`, or throws `WebhookVerificationException`. It fetches and caches the public keys from `/.well-known/webhook-keys` and re-fetches them once before rejecting, so key rotations need no action.
- `WebhookPublicKey` config option: a pinned key, used only when the keys endpoint cannot be reached.
- `WebhookVerifier.VerifyWebhookSignature()` for verifying against keys you supply, with no fetching.

### Changed

- New dependency: `NSec.Cryptography` (with the native `libsodium` package) for Ed25519, which .NET 8 does not provide.
- `CalendarEvent` is no longer sealed; `WebhookEvent` extends it.

## [1.5.1] — 2026-09-22

### Changed

- Updated package metadata. No code or public API changes.

## [1.5.0] — 2026-09-21

### Added

- `Webhooks` resource with `SubscribeWebhookAsync()` and `UnsubscribeWebhookAsync()` for calendar change notifications.
- `SyncState` on `ConnectedAccount`.

## [1.2.0] — 2026-08-27

### Added

- `Description`, `ConferenceData` and `LastModified` exposed on `CalendarEvent`.
- Granted OAuth scopes are reported on the connection status, and a missing scope now raises `CalendarPermissionException`.

## [1.1.1] — 2026-06-03

### Added

- Optional `lng` parameter on the authorization URL, for Connect's localized consent screens.

## [1.1.0] — 2026-05-18

### Fixed

- `ConnectionStatusResponse` now matches the Node SDK wire format.

## [1.0.0] — 2026-04-23

### Added

- Initial release: `Auth`, `Calendars` and `Events` resources over Google Calendar, Microsoft Outlook, Apple Calendar and CalDAV.
- Automatic token refresh on 401, deduplicated across concurrent requests, with an `OnTokensRefreshed` callback.
- `AddMobiscrollConnect()` extension for ASP.NET Core dependency injection.
- Typed exception hierarchy rooted at `MobiscrollConnectException`.

[1.5.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/dotnet-v1.5.1
[1.5.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/dotnet-v1.5.0
[1.2.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/dotnet-v1.2.0
[1.1.1]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/dotnet-v1.1.1
[1.1.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/dotnet-v1.1.0
[1.0.0]: https://github.com/acidb/mobiscroll-connect-sdks/releases/tag/dotnet-v1.0.0
