import type { calendar_v3 } from 'googleapis';
import type { DAVCalendar } from 'tsdav';
import type { VEvent } from 'node-ical';
import type { Event as MicrosoftGraphEvent } from '@microsoft/microsoft-graph-types';

export type MicrosoftTokens = {
  access_token: string;
  refresh_token?: string;
  expires_in?: number;
  expires_at?: number;
  id_token?: string;
  ext_expires_in?: string | number;
  scope?: string;
  token_type?: string;
  [key: string]: unknown;
};

export type AppleCredentials = {
  username: string;
  password: string;
};

export type CalDavCredentials = {
  username: string;
  password: string;
  serverUrl: string;
};

/**
 * Configuration options for the Mobiscroll Connect client
 */
export interface MobiscrollConnectConfig {
  /**
   * Client ID for OAuth authentication
   */
  clientId: string;

  /**
   * Client Secret for OAuth authentication
   */
  clientSecret: string;

  /**
   * Redirect URI for OAuth authentication
   */
  redirectUri: string;

  /**
   * Pinned `whpk_` webhook public key. Used by `webhooks.verifyWebhook()` only when the keys
   * endpoint cannot be reached; it stops verifying once Mobiscroll retires that key.
   */
  webhookPublicKey?: string;
}

export interface ApiResponse<T = unknown> {
  data: T;
  status: number;
  headers: Record<string, string>;
}

export interface ApiErrorResponse {
  message: string;
  code?: string;
  details?: unknown;
  /** Present on a `calendar_permission_required` 403. See {@link CalendarPermissionError}. */
  accounts?: BlockedAccount[];
}

export class MobiscrollConnectError extends Error {
  constructor(
    message: string,
    public code?: string
  ) {
    super(message);
    this.name = 'MobiscrollConnectError';
  }
}

export class AuthenticationError extends MobiscrollConnectError {
  constructor(message: string) {
    super(message, 'AUTHENTICATION_ERROR');
    this.name = 'AuthenticationError';
  }
}

/**
 * A connected account that withheld calendar access on its provider's consent screen.
 */
export interface BlockedAccount {
  provider: 'google' | 'microsoft' | 'apple' | 'caldav';
  account: string;
}

/**
 * Raised when no connected account has the calendar access the request needs.
 *
 * The user completed sign-in but did not grant the calendar permission — Google's consent
 * screen presents it as a separate checkbox. This cannot be repaired server-side, because
 * providers only issue permissions at consent time: the accounts in {@link accounts} have
 * to run the connect flow again and allow calendar access.
 *
 * Extends {@link AuthenticationError}, so existing handlers keep working unchanged.
 */
export class CalendarPermissionError extends AuthenticationError {
  constructor(
    message: string,
    public accounts: BlockedAccount[] = []
  ) {
    super(message);
    this.name = 'CalendarPermissionError';
    this.code = 'CALENDAR_PERMISSION_REQUIRED';
  }
}

export class NotFoundError extends MobiscrollConnectError {
  constructor(message: string) {
    super(message, 'NOT_FOUND_ERROR');
    this.name = 'NotFoundError';
  }
}

export class ValidationError extends MobiscrollConnectError {
  /**
   * @param details - Field-level details, when the API sends them.
   * @param reason - The API's error code, when it sends one: `recurrence_invalid` (the recurrence rule breaks
   *   RFC 5545) or `recurrence_unsupported` (the calendar provider cannot store the rule).
   */
  constructor(
    message: string,
    public details?: unknown,
    public reason?: string
  ) {
    super(message, 'VALIDATION_ERROR');
    this.name = 'ValidationError';
  }
}

export class RateLimitError extends MobiscrollConnectError {
  constructor(
    message: string,
    public retryAfter?: number
  ) {
    super(message, 'RATE_LIMIT_ERROR');
    this.name = 'RateLimitError';
  }
}

export class ServerError extends MobiscrollConnectError {
  constructor(
    message: string,
    public status: number
  ) {
    super(message, 'SERVER_ERROR');
    this.name = 'ServerError';
  }
}

export class NetworkError extends MobiscrollConnectError {
  constructor(message: string) {
    super(message, 'NETWORK_ERROR');
    this.name = 'NetworkError';
  }
}

export enum ProviderEnum {
  Google = 'google',
  Microsoft = 'microsoft',
  Apple = 'apple',
  CalDav = 'caldav',
}

export type ProviderName =
  | ProviderEnum.Google
  | ProviderEnum.Microsoft
  | ProviderEnum.Apple
  | ProviderEnum.CalDav;

export const ProviderNames: ProviderName[] = [
  ProviderEnum.Google,
  ProviderEnum.Microsoft,
  ProviderEnum.Apple,
  ProviderEnum.CalDav,
];

export type Calendar = {
  provider: ProviderName;
  /** The connected account this calendar belongs to. */
  account: string;
  /** `true` when the authenticated connection cannot write to this calendar. */
  readOnly: boolean;
  id: string;
  title: string;
  timeZone: string;
  color: string;
  description: string;
  original:
    | calendar_v3.Schema$CalendarListEntry
    | { id?: string; name?: string; [key: string]: unknown }
    | DAVCalendar;
};

export type EventAttendee = {
  email: string;
  status: 'accepted' | 'declined' | 'tentative' | 'none';
  organizer?: boolean;
};

export type CalendarEventAvailability = 'busy' | 'free';
export type CalendarEventPrivacy = 'public' | 'private' | 'confidential';
export type CalendarEventStatus = 'confirmed' | 'tentative' | 'cancelled';

/**
 * Provider-specific conference metadata, passed through from the upstream
 * provider as-is. Only `provider` is stable across providers — the remaining
 * keys differ per provider (Google returns `conferenceId`/`entryPoints`,
 * Microsoft returns `joinUrl`/`conferenceId`), so narrow them at the call site.
 *
 * For the plain join URL prefer {@link CalendarEvent.conference}.
 */
export interface ConferenceData {
  /**
   * Conference system identifier. Google: the type Google reports (`hangoutsMeet`, `addOn`, or the legacy
   * `eventHangout`, `eventNamedHangout`), or `google-meet` when it reports none. Microsoft: `teams`.
   * Apple, CalDAV: named by the host of the event's URL (`hangoutsMeet`, `teams`, `zoom` or `webex`), `unknown` for any
   * other URL. Ignored on create and update.
   */
  provider?: string;
  /** The join URL, the same value as the event's `conference`. Returned only; ignored on create and update. */
  url?: string;
  /**
   * The conference data exactly as the calendar provider returns it: Google's `conferenceData`, Microsoft's
   * `onlineMeeting`. Absent for Apple and CalDAV, and for Microsoft when the event has no `onlineMeeting`.
   * Returned only; ignored on create and update.
   */
  original?: Record<string, unknown>;
  /**
   * On create or update, `true` generates a meeting link: Google Meet on Google, Teams on Microsoft. Google
   * then ignores `conference`; Microsoft never writes `conference`; Apple and CalDAV ignore `autoGenerate`.
   */
  autoGenerate?: boolean;
  /** The keys of `original`, repeated at the top level for compatibility. We suggest reading `url` and `original` instead: those are the fields that will be kept in the future. */
  [key: string]: unknown;
}

export interface CalendarEvent {
  provider: ProviderName;
  id: string;
  calendarId: string;
  title: string;
  /** Event description or notes. */
  description?: string;
  /** ISO 8601 date-time string, as returned by the API. */
  start: string;
  /** ISO 8601 date-time string, as returned by the API. */
  end: string;
  allDay: boolean;
  /** On an occurrence: the ID of its series. */
  recurringEventId?: string;
  /**
   * On a series master: its rule, with `exceptions` and `lossy`. Masters come from lists with `singleEvents: false`,
   * `eventIds` lookups with `singleEvents: false`, `events.create()`, `events.update()` and webhook deliveries.
   */
  recurrence?: EventRecurrence;
  color?: string;
  location?: string;
  attendees?: EventAttendee[];
  custom?: Record<string, unknown>;
  conference?: string;
  /** Provider-specific conference metadata; use it for details beyond `conference`. */
  conferenceData?: ConferenceData;
  availability?: CalendarEventAvailability;
  privacy?: CalendarEventPrivacy;
  status?: CalendarEventStatus;
  /** ISO 8601 timestamp of the last modification, e.g. `2026-03-10T13:36:08.000Z`. */
  lastModified?: string;
  link?: string;
  original: calendar_v3.Schema$Event | MicrosoftGraphEvent | VEvent;
}

/**
 * The `conference` of an event in a webhook delivery: the object Connect delivers, not the join-URL string
 * that `events.list()` returns. The same conference is also in the event's `conferenceData`.
 */
export interface WebhookConference {
  /** The join URL. */
  url?: string;
  /** Conference system identifier, e.g. `hangoutsMeet`, `google-meet`, `teams`, `zoom`, `webex` or `unknown`. */
  provider?: string;
  /** The same value as `provider`. */
  meetingProvider?: string;
  /** The conference data exactly as the calendar provider returns it: Google's `conferenceData`, Microsoft's `onlineMeeting`. */
  data?: Record<string, unknown>;
}

/**
 * An event in a webhook delivery. `start` and `end` are ISO 8601 strings.
 *
 * Deleted Microsoft, Apple and CalDAV events arrive as placeholders without `original`; rely only on `id`,
 * `provider`, `calendarId` and `changeType` for a `deleted` event.
 */
export interface WebhookEvent extends Omit<
  CalendarEvent,
  'lastModified' | 'original' | 'conference'
> {
  /** ISO 8601 timestamp of the last modification; for a deleted placeholder, when the deletion was detected. */
  lastModified: string;
  /** Provider-native event; absent on deleted placeholders. */
  original?: CalendarEvent['original'];
  /** The delivered conference object; see {@link WebhookConference}. */
  conference?: WebhookConference;
  changeType: 'created' | 'updated' | 'deleted';
}

export type RecurrenceFrequency = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'YEARLY';

export type RecurrenceWeekday = 'MO' | 'TU' | 'WE' | 'TH' | 'FR' | 'SA' | 'SU';

/**
 * A recurrence rule to write. Every field means what the same part of an RFC 5545 `RRULE` means, on every provider;
 * a rule a provider cannot store exactly is rejected with a {@link ValidationError} whose `reason` is
 * `recurrence_unsupported`.
 */
export interface RecurrenceRule {
  frequency: RecurrenceFrequency;
  interval?: number;
  /** Number of occurrences. Not together with `until`. */
  count?: number;
  /** Last possible date-time, `YYYYMMDDTHHMMSSZ` in UTC, or a date, `YYYYMMDD`. Not together with `count`. */
  until?: string;
  /** Weekday codes; in a `MONTHLY` or `YEARLY` rule a code can carry an ordinal, e.g. `2TU` or `-1FR`. */
  byDay?: string[];
  byMonthDay?: number[];
  byMonth?: number[];
  /** Positions that pick occurrences from the set the other `by` fields select in each period, e.g. `[-1]` for the last. */
  bySetPos?: number[];
  /** The first day of the week, default `MO`. */
  weekStart?: RecurrenceWeekday;
}

/**
 * The rule of a recurring series as the API returns it, on series masters. It can be sent back in `events.update()`:
 * the same rule leaves the series and its exceptions untouched, and `exceptions` is ignored on write.
 */
export interface EventRecurrence extends Omit<RecurrenceRule, 'frequency'> {
  /** Absent for a rule repeating more often than daily (made outside Connect); `lossy` is then `true`. */
  frequency?: RecurrenceFrequency;
  /**
   * The original start of every deleted or changed occurrence of the whole series, `YYYYMMDDTHHMMSSZ` in UTC
   * (UTC midnight for an all-day series), ascending; `[]` when there are none.
   */
  exceptions: string[];
  /**
   * `true` when the provider's rule has a part no field describes (the full rule is in the event's `original`), or
   * when `exceptions` may be incomplete because the series could not be read. Updating with a `recurrence` whose
   * `lossy` is `true` is rejected with a {@link ValidationError}.
   */
  lossy: boolean;
}

export type RecurrenceUpdateMode = 'this' | 'following' | 'all';

export interface EventCreateData {
  provider: ProviderName;
  calendarId: string;
  title: string;
  start: Date | string;
  end: Date | string;
  description?: string;
  location?: string;
  allDay?: boolean;
  attendees?: string[];
  recurrence?: RecurrenceRule;
  custom?: Record<string, unknown>;
  /** Conference meeting URL to attach to the event. */
  conference?: string;
  /** Conference options, e.g. `{ autoGenerate: true }` to create a provider meeting link. */
  conferenceData?: ConferenceData;
  availability?: CalendarEventAvailability;
  privacy?: CalendarEventPrivacy;
  status?: CalendarEventStatus;
}

/** The fields of an event that `null` removes in an update. */
type EventUpdateRemovable =
  | 'title'
  | 'description'
  | 'location'
  | 'attendees'
  | 'custom'
  | 'availability'
  | 'privacy'
  | 'status'
  | 'conference';

/**
 * The body of {@link EventsResource.update}. A field left out keeps its value. `null` removes it: `title`,
 * `description`, `location`, `attendees` and `custom` are emptied, `availability` goes back to `'busy'`, `privacy` to
 * the calendar provider's default and `status` to `'confirmed'`, and `conference` removes the conference link on
 * Google, Apple and CalDAV (Microsoft keeps its online meeting). `start`, `end` and `allDay` cannot be removed.
 */
export interface EventUpdateData
  extends Omit<Partial<EventCreateData>, 'recurrence' | EventUpdateRemovable>,
    Partial<{ [K in EventUpdateRemovable]: EventCreateData[K] | null }> {
  eventId: string;
  recurringEventId?: string;
  /**
   * For an occurrence (`eventId`) of the series `recurringEventId`: `'this'` changes the occurrence, `'all'` the
   * whole series, `'following'` splits the series, and the occurrences from this one on become a new series with a
   * new ID, which the update returns.
   */
  updateMode?: RecurrenceUpdateMode;
  /**
   * Replaces the whole rule of a series; a changed rule keeps the exceptions that still fall on it. Leave it out to keep
   * the rule. An update cannot turn a series into a single event: delete the series and create the event again.
   */
  recurrence?: RecurrenceRule | EventRecurrence;
}

export type CreateEventData = EventCreateData;
export type UpdateEventData = EventUpdateData;

export interface EventDeleteData {
  calendarId: string;
  eventId: string;
  recurringEventId?: string;
  deleteMode?: RecurrenceUpdateMode;
}

export type DeleteEventParams = EventDeleteData & { provider: ProviderName };

export type EventResponse = CalendarEvent;

export type DeleteEventResponse = void;

export type EventListParams = {
  pageSize?: number;
  start?: Date | string;
  end?: Date | string;
  calendarIds?: {
    [key in ProviderName]?: string[];
  };
  nextPageToken?: string;
  /**
   * @deprecated Apple paging state is encoded in nextPageToken; this field is ignored.
   */
  appleToken?: Record<string, { lastIndex?: number }>;
  /**
   * `true` (default) expands recurring events into their occurrences within `start` and `end`;
   * `false` returns each series once, as its master event.
   */
  singleEvents?: boolean;
  /**
   * With `singleEvents: true`, also returns the deleted occurrences of series that still exist,
   * as events with `status: 'cancelled'`. Default `false`. Ignored with `singleEvents: false`.
   * Applies to the normal list and to `eventIds`.
   */
  includeCancelled?: boolean;
  /**
   * Returns only these events, given as event ids per provider and calendar id, and sent
   * JSON-encoded like `calendarIds`. At most 40 ids per request (more is rejected with a
   * `ValidationError`). Cannot be combined with `calendarIds` (`ValidationError`) and is not
   * available with the `free-busy` scope (HTTP 403, an `AuthenticationError`).
   *
   * With `singleEvents: false`, each series master or single event comes back (never an occurrence,
   * modified or not), in the order of the ids, without a time window. With `singleEvents: true`
   * (default), each id returns what the list returns for it inside `start` and `end`: the
   * occurrences of a series, never its master, or a single event when it overlaps the window.
   * Missing or deleted ids are left out, without an error.
   *
   * A `nextPageToken` from such a request is only valid with the same `eventIds`,
   * `singleEvents`, `includeCancelled`, `start` and `end`.
   */
  eventIds?: {
    [key in ProviderName]?: Record<string, string[]>;
  };
};

export interface EventsListResponse {
  events: CalendarEvent[];
  pageSize?: number;
  nextPageToken?: string;
  /**
   * One message per provider queried for the page, keyed by provider name: whether it returned
   * events, or its error. With `eventIds`, a calendar no connected account can read is its
   * provider's error (that calendar's ids are then left out of `events`). Connect sends it in
   * every response from 1.8.0 on; absent from an older server.
   */
  info?: Partial<Record<ProviderName, string>>;
}

/**
 * Common Authorization parameters
 */
export interface AuthorizeParams {
  /**
   * External user identifier from the client application
   */
  userId: string;

  /**
   * Optional scope parameter to request specific access levels ('read-write' | 'free-busy' | 'read')
   */
  scope?: string;

  /**
   * Optional state parameter to maintain across the flow
   */
  state?: string;

  /**
   * Optional providers parameter (comma-separated list: 'google,apple,microsoft,caldav')
   */
  providers?: string;

  /**
   * Optional language code for the Connect authorization pages, e.g. `'es'`.
   * For the languages Connect supports, see https://mobiscroll.com/docs/connect/localization#supported-languages
   *
   * Passed to the authorize URL as `lng`. When omitted, the Connect UI falls back to the
   * browser's Accept-Language header, then English.
   */
  lng?: string;

  /**
   * Optional color scheme of the Connect authorization pages: `'light'`, `'dark'` or `'auto'`
   * (follows the device setting). When omitted, the project's default theme applies.
   */
  theme?: 'light' | 'dark' | 'auto';
}

/**
 * OAuth2 token response
 */
export interface TokenResponse {
  /**
   * JWT bearer token for API authentication
   */
  access_token: string;

  /**
   * Token type (always "Bearer")
   */
  token_type: string;

  /**
   * Token lifetime in seconds
   */
  expires_in?: number;

  refresh_token?: string;
}

/**
 * Connected account information
 */
export interface ConnectedAccount {
  /**
   * Account identifier (usually email)
   */
  id: string;

  display?: string;

  /**
   * Scopes the provider actually granted for this account.
   *
   * Not necessarily the scopes Connect asked for: Google's consent screen lets the user
   * untick the calendar permission and still complete sign-in. Empty for Apple and
   * CalDav, which authenticate with a username and app password.
   */
  grantedScopes: string[];

  /**
   * Whether this account granted calendar access sufficient for your project's scope.
   *
   * `false` means the account is connected but no calendars can be read from it — the
   * user has to reconnect and allow calendar access. `null` means the question does not
   * apply (Apple, CalDav) or no scopes were recorded for the account.
   */
  calendarPermissionGranted: boolean | null;

  /**
   * Whether the stored credentials for this account still work.
   *
   * `reauth_required` means the provider has rejected them — the user revoked access, an
   * administrator withdrew consent, or the credentials were invalidated — so the account's
   * calendars have stopped syncing. It cannot be repaired from your backend; send the user
   * through the connect flow again.
   *
   * `mailbox_unavailable` (Microsoft only, from Connect 1.7.1) means the account signed in but
   * has no mailbox Microsoft will serve, for example a work account without an Exchange Online
   * licence, so it lists no calendars. Reconnecting does not help: the user's IT admin has to
   * give the account a mailbox. It returns to `active` once the account's calendars can be listed.
   *
   * Distinct from `calendarPermissionGranted`, which records what was agreed at consent time and
   * never changes afterwards. An account with no observed failure is `active`.
   */
  syncState: 'active' | 'reauth_required' | 'mailbox_unavailable';

  /** ISO 8601 timestamp of the last `syncState` change, or `null` if it has never changed. */
  syncStateUpdatedAt: string | null;
}

/**
 * Connection status response
 */
export interface ConnectionStatusResponse {
  /**
   * Connected accounts per provider
   */
  connections: {
    google: ConnectedAccount[];
    microsoft: ConnectedAccount[];
    apple: ConnectedAccount[];
    caldav: ConnectedAccount[];
  };

  /**
   * Whether the account limit has been reached
   */
  limitReached: boolean;
}

export type DisconnectParams = {
  provider: 'google' | 'microsoft' | 'apple' | 'caldav';
  /**
   * `id` of the account to disconnect, from `getConnectionStatus()` (`connections[provider][].id`).
   * Omit to disconnect every account of the provider.
   */
  account?: string;
};

export interface DisconnectResponse {
  success: boolean;
  message?: string;
}

export interface RevokeResponse {
  success: boolean;
}

/**
 * Parameters for subscribing to webhook notifications on a calendar
 */
export interface SubscribeWebhookParams {
  provider: ProviderName;
  calendarId: string;
  /** Auto-generated server-side when omitted. */
  channelId?: string;
  /** Provider-specific expiration timestamp (ms epoch). */
  expiration?: number;
  /**
   * The channel's webhook mode, named like the `events.list()` parameter. `false` is series mode:
   * for a Google calendar, a changed recurring series is delivered as its master event instead of
   * every occurrence. `true` delivers every occurrence. Outlook, iCloud and CalDAV deliver the
   * series master in both modes. When omitted, the channel keeps the mode of the subscription it
   * replaces, otherwise the application's setting (set on the dashboard) applies. A non-boolean value
   * is rejected with a `ValidationError`.
   */
  singleEvents?: boolean;
}

export interface WebhookSubscription {
  channelId: string;
  /** Present for Google. */
  resourceId?: string;
  /** ISO 8601 timestamp; present for some providers. */
  expiration?: string;
}

export interface SubscribeWebhookResponse {
  success: boolean;
  provider: string;
  subscription: WebhookSubscription;
  serverWebhookUrl: string;
  channelId: string;
  /** The mode the channel was created with: `false` is series mode, `true` is every occurrence. */
  singleEvents?: boolean;
}

/**
 * Parameters for unsubscribing from webhook notifications on a calendar
 */
export interface UnsubscribeWebhookParams {
  provider: ProviderName;
  channelId: string;
  /** Required by some providers (e.g. Google) to fully unsubscribe. */
  resourceId?: string;
}

export interface UnsubscribeWebhookResponse {
  success: boolean;
  /**
   * Explanatory message, e.g. when the provider-side subscription had already expired.
   * `success` is still `true` in that case — treat the response as final regardless.
   */
  message?: string;
}

/**
 * Request headers of a webhook delivery: a plain header object (Node `IncomingHttpHeaders`,
 * any casing) or a Fetch API `Headers` instance.
 */
export type WebhookHeaders =
  | Record<string, string | string[] | undefined>
  | { get(name: string): string | null };

export interface VerifyWebhookSignatureOptions {
  /** Maximum age, in seconds, of `webhook-timestamp` in either direction. Default 300. */
  toleranceSeconds?: number;
  /** Current Unix time in seconds; defaults to the system clock. */
  now?: number;
}

/**
 * A verified webhook delivery sent by Mobiscroll Connect to the project's webhook URL.
 */
export interface WebhookDelivery {
  provider: ProviderName;
  userId: string;
  calendarId: string;
  events: WebhookEvent[];
  changeType?: 'created' | 'updated' | 'deleted' | 'mixed';
  /** ISO 8601 timestamp of when Connect processed the change. */
  timestamp: string;
  metadata: {
    channelId: string;
    eventCount: number;
    isInitialSync?: boolean;
  };
}

export type WebhookVerificationFailure =
  | 'missing_headers'
  | 'invalid_timestamp'
  | 'timestamp_out_of_tolerance'
  | 'no_public_keys'
  | 'no_matching_signature'
  | 'invalid_payload';

/**
 * Thrown when a webhook delivery fails verification. Do not process the delivery. Respond with
 * `503` when `reason` is `no_public_keys` (the keys could not be fetched, so Connect retries), and
 * with `401` otherwise (Connect does not retry).
 */
export class WebhookVerificationError extends MobiscrollConnectError {
  constructor(
    message: string,
    public reason: WebhookVerificationFailure
  ) {
    super(message, 'WEBHOOK_VERIFICATION_ERROR');
    this.name = 'WebhookVerificationError';
  }
}
