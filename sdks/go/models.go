package mobiscroll

import (
	"encoding/json"
	"fmt"
	"time"
)

// Ptr returns a pointer to v. It is a convenience for filling out optional
// pointer fields on parameter structs inline:
//
//	client.Events().List(ctx, &mobiscroll.EventListParams{PageSize: mobiscroll.Ptr(50)})
func Ptr[T any](v T) *T { return &v }

// TokenResponse is the OAuth2 token payload returned by the API.
type TokenResponse struct {
	AccessToken  string `json:"access_token"`
	TokenType    string `json:"token_type,omitempty"`
	ExpiresIn    int    `json:"expires_in,omitempty"`
	RefreshToken string `json:"refresh_token,omitempty"`
}

// mergedWith returns a new TokenResponse that overlays incoming on top of t,
// preserving the existing refresh_token if incoming omits one.
func (t *TokenResponse) mergedWith(incoming *TokenResponse) *TokenResponse {
	out := *incoming
	if out.RefreshToken == "" && t != nil {
		out.RefreshToken = t.RefreshToken
	}
	return &out
}

// AuthURLParams is the input to Auth.GenerateAuthURL.
type AuthURLParams struct {
	UserID    string     // required
	Scope     string     // optional: "read-write" | "free-busy" | "read"
	State     string     // optional CSRF state
	Providers []Provider // optional: restrict to specific providers
	Lng       string     // optional: Connect page language, e.g. "es"; falls back to Accept-Language then English. Supported languages: https://mobiscroll.com/docs/connect/localization#supported-languages
	Theme     string     // optional: Connect page color scheme, "light" | "dark" | "auto" (follows the device setting); empty applies the project's default theme
}

// BlockedAccount is a connected account that withheld calendar access on its
// provider's consent screen.
type BlockedAccount struct {
	Provider string `json:"provider"`
	Account  string `json:"account"`
}

// ConnectedAccount is one connected account under a provider.
type ConnectedAccount struct {
	ID      string `json:"id"`
	Display string `json:"display,omitempty"`

	// GrantedScopes are the scopes the provider actually granted for this account, which
	// are not necessarily the ones Connect asked for: Google's consent screen lets the
	// user untick the calendar permission and still complete sign-in. Empty for Apple and
	// CalDav, which authenticate with a username and app password.
	GrantedScopes []string `json:"grantedScopes,omitempty"`

	// CalendarPermissionGranted reports whether this account granted calendar access
	// sufficient for the project's scope. False means the account is connected but no
	// calendars can be read from it until the user reconnects and allows access. Nil
	// means the question does not apply (Apple, CalDav) or no scopes were recorded.
	CalendarPermissionGranted *bool `json:"calendarPermissionGranted,omitempty"`

	// SyncState reports whether the stored credentials for this account still work:
	// "active", or "reauth_required" once the provider has rejected them. It is distinct
	// from CalendarPermissionGranted, which records what was agreed at consent time and
	// never changes afterwards. An account with no observed failure is "active". It cannot
	// be repaired server-side — the user must run the connect flow again.
	//
	// "mailbox_unavailable" (Microsoft only, from Connect 1.7.1) means the account signed
	// in but has no mailbox Microsoft will serve, for example a work account without an
	// Exchange Online licence, so it lists no calendars. Reconnecting does not help: the
	// user's IT admin has to give the account a mailbox. It returns to "active" once the
	// account's calendars can be listed.
	SyncState string `json:"syncState,omitempty"`

	// SyncStateUpdatedAt is the ISO 8601 time SyncState last changed, empty if never.
	SyncStateUpdatedAt string `json:"syncStateUpdatedAt,omitempty"`
}

// ConnectionStatus is the result of Auth.GetConnectionStatus. Connections is
// keyed by lowercase provider name to match the API wire form.
type ConnectionStatus struct {
	Connections  map[Provider][]ConnectedAccount `json:"connections"`
	LimitReached bool                            `json:"limitReached"`
}

// DisconnectParams is the input to Auth.Disconnect.
type DisconnectParams struct {
	Provider Provider // required
	// Account is optional: the ID of one account from GetConnectionStatus
	// (Connections[provider][].ID). Empty disconnects every account of the provider.
	Account string
}

// DisconnectResponse is the result of Auth.Disconnect.
type DisconnectResponse struct {
	Success bool   `json:"success"`
	Message string `json:"message,omitempty"`
}

// RevokeResponse is the result of Auth.Revoke.
type RevokeResponse struct {
	Success bool `json:"success"`
}

// Calendar is a calendar exposed by one of the supported providers.
type Calendar struct {
	Provider    Provider `json:"provider"`
	ID          string   `json:"id"`
	Title       string   `json:"title"`
	TimeZone    string   `json:"timeZone"`
	Color       string   `json:"color"`
	Description string   `json:"description"`
	// Account is the connected account this calendar belongs to.
	Account string `json:"account"`
	// ReadOnly is true when the authenticated connection cannot write to this calendar.
	ReadOnly bool            `json:"readOnly"`
	Original json.RawMessage `json:"original,omitempty"`
}

// Attendee is one attendee on an event.
type Attendee struct {
	Email     string `json:"email"`
	Status    string `json:"status,omitempty"`
	Organizer *bool  `json:"organizer,omitempty"`
}

// RecurrenceRule is a recurrence rule to write, as the Recurrence of
// EventCreateData and EventUpdateData. Every field means what the same part of
// an RFC 5545 RRULE means, on every provider; a rule a provider cannot store
// exactly is rejected with a *ValidationError whose Reason is
// "recurrence_unsupported".
//
// Frequency is required: "DAILY", "WEEKLY", "MONTHLY" or "YEARLY". Count (the
// number of occurrences) and Until (the last possible date-time,
// "YYYYMMDDTHHMMSSZ" in UTC, or a date, "YYYYMMDD") cannot be combined. ByDay
// holds weekday codes ("MO" ... "SU"); in a "MONTHLY" or "YEARLY" rule a code
// can carry an ordinal, for example "2TU" or "-1FR". BySetPos picks
// occurrences from the set the other By fields select in each period, for
// example []int{-1} for the last one. WeekStart is the first day of the week
// ("MO" ... "SU"); empty is "MO". BySetPos and WeekStart are available from
// version 1.8.0.
type RecurrenceRule struct {
	Frequency  string   `json:"frequency"`
	Interval   *int     `json:"interval,omitempty"`
	Count      *int     `json:"count,omitempty"`
	Until      string   `json:"until,omitempty"`
	ByDay      []string `json:"byDay,omitempty"`
	ByMonthDay []int    `json:"byMonthDay,omitempty"`
	ByMonth    []int    `json:"byMonth,omitempty"`
	BySetPos   []int    `json:"bySetPos,omitempty"`
	WeekStart  string   `json:"weekStart,omitempty"`
}

// EventRecurrence is the rule of a recurring series as the API returns it, in
// CalendarEvent.Recurrence of a series master. Occurrences and single events
// have none (nil); an occurrence's RecurringEventID names its series.
//
// Frequency is empty for a rule that repeats more often than daily (made
// outside Connect); Lossy is then true. Exceptions holds the original start of
// every deleted or changed occurrence of the whole series, "YYYYMMDDTHHMMSSZ"
// in UTC (UTC midnight for an all-day series), ascending, kept as the strings
// the API sends and not parsed; it is empty when there are none. Lossy is true
// when the provider's rule has a part no field describes (the full rule is in
// the event's Original), or when Exceptions may be incomplete because the
// series could not be read. Updating with a Rule() whose Lossy is true is
// rejected with a *ValidationError.
//
// Available from version 1.8.0. Fields the API adds later are ignored.
type EventRecurrence struct {
	Frequency  string   `json:"frequency,omitempty"`
	Interval   *int     `json:"interval,omitempty"`
	Count      *int     `json:"count,omitempty"`
	Until      string   `json:"until,omitempty"`
	ByDay      []string `json:"byDay,omitempty"`
	ByMonthDay []int    `json:"byMonthDay,omitempty"`
	ByMonth    []int    `json:"byMonth,omitempty"`
	BySetPos   []int    `json:"bySetPos,omitempty"`
	WeekStart  string   `json:"weekStart,omitempty"`
	Exceptions []string `json:"exceptions,omitempty"`
	Lossy      bool     `json:"lossy,omitempty"`
}

// Rule returns the rule part of r (without Exceptions and Lossy) as a
// *RecurrenceRule, so a returned recurrence can be sent back as the Recurrence
// of EventUpdateData: the same rule leaves the series and its exceptions
// untouched. The result shares no memory with r. It returns nil when r is nil.
func (r *EventRecurrence) Rule() *RecurrenceRule {
	if r == nil {
		return nil
	}
	rule := &RecurrenceRule{
		Frequency: r.Frequency,
		Until:     r.Until,
		WeekStart: r.WeekStart,
	}
	if r.Interval != nil {
		v := *r.Interval
		rule.Interval = &v
	}
	if r.Count != nil {
		v := *r.Count
		rule.Count = &v
	}
	rule.ByDay = append([]string(nil), r.ByDay...)
	rule.ByMonthDay = append([]int(nil), r.ByMonthDay...)
	rule.ByMonth = append([]int(nil), r.ByMonth...)
	rule.BySetPos = append([]int(nil), r.BySetPos...)
	return rule
}

// CalendarEvent is an event returned by the API. The field set mirrors the
// Node SDK's response shape exactly.
type CalendarEvent struct {
	Provider         Provider       `json:"provider"`
	ID               string         `json:"id"`
	CalendarID       string         `json:"calendarId"`
	Title            string         `json:"title"`
	Description      string         `json:"description,omitempty"`
	Start            *time.Time     `json:"start,omitempty"`
	End              *time.Time     `json:"end,omitempty"`
	AllDay           bool           `json:"allDay,omitempty"`
	RecurringEventID string         `json:"recurringEventId,omitempty"`
	Color            string         `json:"color,omitempty"`
	Location         string         `json:"location,omitempty"`
	Attendees        []Attendee     `json:"attendees,omitempty"`
	Custom           map[string]any `json:"custom,omitempty"`
	Conference       string         `json:"conference,omitempty"`
	// ConferenceData carries provider-specific conference metadata; its keys vary
	// per provider, so it is left unmapped. For the plain join URL use Conference.
	ConferenceData map[string]any `json:"conferenceData,omitempty"`
	Availability   string         `json:"availability,omitempty"`
	Privacy        string         `json:"privacy,omitempty"`
	Status         string         `json:"status,omitempty"`
	// LastModified is an ISO 8601 timestamp, e.g. "2026-03-10T13:36:08.000Z".
	LastModified string                     `json:"lastModified,omitempty"`
	Link         string                     `json:"link,omitempty"`
	Original     json.RawMessage            `json:"original,omitempty"`
	Additional   map[string]json.RawMessage `json:"-"`
	// Recurrence is the rule of a recurring series, set on a series master: in
	// a list with SingleEvents false (also with EventIDs), in what Events.Create
	// and Events.Update return, and in a webhook delivery (a deleted master has
	// none). Nil on an occurrence and on a single event; RecurringEventID names
	// the series of an occurrence. With UpdateMode "following" on an occurrence,
	// Events.Update returns the new series, which has a new ID. Available from
	// version 1.8.0.
	Recurrence *EventRecurrence `json:"recurrence,omitempty"`
}

// EventListParams is the input to Events.List. All fields are optional.
type EventListParams struct {
	Start         *time.Time            // ISO-8601 lower bound
	End           *time.Time            // ISO-8601 upper bound
	CalendarIDs   map[Provider][]string // provider → calendar IDs; JSON-encoded as a single query param
	PageSize      *int                  // capped at 1000 server-side
	NextPageToken string                // pagination cursor
	// SingleEvents is true by default: recurring events are expanded into their
	// occurrences within Start and End. false returns each series once, as its
	// master event. Nil is not sent.
	SingleEvents *bool
	// IncludeCancelled, with SingleEvents true, also returns the deleted
	// occurrences of series that still exist, as events with Status
	// "cancelled". Default false. Ignored with SingleEvents false. Applies to
	// the normal list and to EventIDs. Nil is not sent; an explicit false is.
	IncludeCancelled *bool
	// EventIDs returns only these events, given as event IDs per provider and
	// calendar ID, and sent JSON-encoded in a single query parameter like
	// CalendarIDs (for example {"google":{"ana@example.com":["abc123"]}}).
	// At most 40 IDs per request (more is rejected with a *ValidationError).
	// Cannot be combined with CalendarIDs (*ValidationError) and is not
	// available with the free-busy scope (HTTP 403, an *AuthenticationError).
	//
	// With SingleEvents false, each series master or single event comes back (never an
	// occurrence, modified or not), in the order of the IDs, without a time window. With
	// SingleEvents true (default), each ID returns what the list returns for
	// it inside Start and End: the occurrences of a series, never its master,
	// or a single event when it overlaps the window. Missing or deleted IDs
	// are left out, without an error.
	//
	// A NextPageToken from such a request is only valid with the same
	// EventIDs, SingleEvents, IncludeCancelled, Start and End.
	//
	// A nil map is not sent. A non-nil empty map is sent as {}, which the
	// server rejects with a *ValidationError, so an empty filter never turns
	// into an unfiltered list.
	EventIDs map[Provider]map[string][]string
}

// EventsListResponse is the paginated response from Events.List.
type EventsListResponse struct {
	Events        []CalendarEvent `json:"events"`
	PageSize      *int            `json:"pageSize,omitempty"`
	NextPageToken string          `json:"nextPageToken,omitempty"`
	// Info holds one message per provider queried for the page, keyed by
	// provider: whether it returned events, or its error. With EventIDs, a
	// calendar no connected account can read is its provider's error (that
	// calendar's IDs are then left out of Events). Connect sends it in every
	// response from 1.8.0 on; nil when absent (an older server).
	Info map[Provider]string `json:"info,omitempty"`
}

// EventCreateData is the body for Events.Create. Recurrence creates a recurring
// series; the returned event is its master, with Recurrence set.
type EventCreateData struct {
	Provider     Provider        `json:"provider"`
	CalendarID   string          `json:"calendarId"`
	Title        string          `json:"title"`
	Start        time.Time       `json:"start"`
	End          time.Time       `json:"end"`
	Description  string          `json:"description,omitempty"`
	Location     string          `json:"location,omitempty"`
	AllDay       *bool           `json:"allDay,omitempty"`
	Attendees    []string        `json:"attendees,omitempty"`
	Recurrence   *RecurrenceRule `json:"recurrence,omitempty"`
	Custom       map[string]any  `json:"custom,omitempty"`
	Availability string          `json:"availability,omitempty"`
	Privacy      string          `json:"privacy,omitempty"`
	Status       string          `json:"status,omitempty"`
	// Conference is a conference meeting URL to attach to the event.
	Conference string `json:"conference,omitempty"`
	// ConferenceData holds conference options, e.g. AutoGenerate to create a
	// provider meeting link.
	ConferenceData *EventConferenceData `json:"conferenceData,omitempty"`
}

// EventConferenceData is the conference options of an event create or update.
type EventConferenceData struct {
	// AutoGenerate, when true, generates a provider meeting link where
	// supported (Google Meet, Microsoft Teams); Conference and Provider are
	// then ignored.
	AutoGenerate *bool `json:"autoGenerate,omitempty"`
	// Provider is optional; the calendar provider decides the conference type
	// when the event is written.
	Provider string `json:"provider,omitempty"`
}

// EventUpdateData is the body for Events.Update. EventID is required; all
// other fields are optional patches.
//
// For an occurrence of a recurring series, set RecurringEventID and
// UpdateMode. UpdateMode "following" splits the series at the occurrence, and
// the returned event is the new series, with a new ID.
//
// Recurrence replaces the whole rule of a series, and nil keeps the rule; an
// update cannot turn a series into a single event. A returned EventRecurrence can be sent back as
// Recurrence with its Rule method.
//
// A field left empty is left out of the request and the API keeps its value. To
// remove a value, name the field in Clear.
type EventUpdateData struct {
	Provider         Provider        `json:"provider"`
	CalendarID       string          `json:"calendarId"`
	EventID          string          `json:"eventId"`
	RecurringEventID string          `json:"recurringEventId,omitempty"`
	UpdateMode       string          `json:"updateMode,omitempty"` // "this" | "following" | "all"
	Title            string          `json:"title,omitempty"`
	Description      string          `json:"description,omitempty"`
	Location         string          `json:"location,omitempty"`
	Start            *time.Time      `json:"start,omitempty"`
	End              *time.Time      `json:"end,omitempty"`
	AllDay           *bool           `json:"allDay,omitempty"`
	Attendees        []string        `json:"attendees,omitempty"`
	Recurrence       *RecurrenceRule `json:"recurrence,omitempty"`
	Custom           map[string]any  `json:"custom,omitempty"`
	Availability     string          `json:"availability,omitempty"`
	Privacy          string          `json:"privacy,omitempty"`
	Status           string          `json:"status,omitempty"`
	// Conference is a conference meeting URL to attach to the event.
	Conference string `json:"conference,omitempty"`
	// ConferenceData holds conference options, e.g. AutoGenerate to create a
	// provider meeting link.
	ConferenceData *EventConferenceData `json:"conferenceData,omitempty"`

	// Clear names the fields the update removes. Each is sent as null, which
	// removes the value of the field (the other fields are left out, and the API
	// keeps them). A field that is also set is still removed. Use the ClearTitle
	// to ClearConference constants; any other name makes Events.Update return an
	// error before anything is sent. It is never part of the JSON itself.
	Clear []EventField `json:"-"`
}

// EventField names a field of an event that an update can remove, in
// EventUpdateData.Clear.
type EventField string

// The fields EventUpdateData.Clear accepts. Sent as null, the API removes the
// value of title, description, location, attendees and custom, sets
// availability back to "busy", privacy to the calendar provider's default and
// status to "confirmed", and removes the conference link on Google, Apple and
// CalDAV (Microsoft keeps its online meeting).
const (
	ClearTitle        EventField = "title"
	ClearDescription  EventField = "description"
	ClearLocation     EventField = "location"
	ClearAttendees    EventField = "attendees"
	ClearCustom       EventField = "custom"
	ClearAvailability EventField = "availability"
	ClearPrivacy      EventField = "privacy"
	ClearStatus       EventField = "status"
	ClearConference   EventField = "conference"
)

// validateClear returns an error for a name in Clear that is not one of the
// constants above.
func (d EventUpdateData) validateClear() error {
	for _, f := range d.Clear {
		switch f {
		case ClearTitle, ClearDescription, ClearLocation, ClearAttendees, ClearCustom,
			ClearAvailability, ClearPrivacy, ClearStatus, ClearConference:
		default:
			return fmt.Errorf("mobiscroll: EventUpdateData.Clear: %q is not a field that an update can remove", string(f))
		}
	}
	return nil
}

// MarshalJSON writes the update as the API receives it. Without Clear the
// output is the struct's own JSON, byte for byte as in 1.7.x; with Clear each
// named field is written as null after the others.
func (d EventUpdateData) MarshalJSON() ([]byte, error) {
	if err := d.validateClear(); err != nil {
		return nil, err
	}
	type plain EventUpdateData // no methods, so no recursion
	cleared := d
	for _, f := range d.Clear {
		switch f {
		case ClearTitle:
			cleared.Title = ""
		case ClearDescription:
			cleared.Description = ""
		case ClearLocation:
			cleared.Location = ""
		case ClearAttendees:
			cleared.Attendees = nil
		case ClearCustom:
			cleared.Custom = nil
		case ClearAvailability:
			cleared.Availability = ""
		case ClearPrivacy:
			cleared.Privacy = ""
		case ClearStatus:
			cleared.Status = ""
		case ClearConference:
			cleared.Conference = ""
		}
	}
	body, err := json.Marshal(plain(cleared))
	if err != nil || len(d.Clear) == 0 {
		return body, err
	}
	seen := map[EventField]bool{}
	for _, f := range d.Clear {
		if seen[f] {
			continue
		}
		seen[f] = true
		body = append(body[:len(body)-1], fmt.Sprintf(`,%q:null}`, string(f))...)
	}
	return body, nil
}

// EventDeleteParams is the input to Events.Delete.
type EventDeleteParams struct {
	Provider         Provider
	CalendarID       string
	EventID          string
	RecurringEventID string // optional
	DeleteMode       string // optional: "this" | "following" | "all"
}

// SubscribeWebhookParams is the body for Webhooks.SubscribeWebhook. Provider
// and CalendarID are required.
type SubscribeWebhookParams struct {
	Provider   Provider `json:"provider"`
	CalendarID string   `json:"calendarId"`
	// ChannelID is auto-generated server-side when omitted.
	ChannelID string `json:"channelId,omitempty"`
	// Expiration is a provider-specific timestamp (ms epoch).
	Expiration *int64 `json:"expiration,omitempty"`
	// SingleEvents is the channel's webhook mode, named like the
	// EventListParams field. false is series mode: a changed recurring series
	// is delivered as its master event, followed by its edited occurrences,
	// instead of every occurrence. true delivers every occurrence on a Google
	// calendar; Outlook, iCloud and CalDAV deliver the series master only.
	// When nil (omitted from the body), the channel keeps the mode of the
	// subscription it replaces, otherwise the application's setting (set on
	// the dashboard) applies. A non-boolean value is rejected with a
	// *ValidationError.
	SingleEvents *bool `json:"singleEvents,omitempty"`
}

// WebhookSubscription describes the provider-side subscription created by
// Webhooks.SubscribeWebhook.
type WebhookSubscription struct {
	ChannelID string `json:"channelId"`
	// ResourceID is present for Google.
	ResourceID string `json:"resourceId,omitempty"`
	// Expiration is an ISO 8601 timestamp; present for some providers.
	Expiration string `json:"expiration,omitempty"`
}

// SubscribeWebhookResponse is the result of Webhooks.SubscribeWebhook.
type SubscribeWebhookResponse struct {
	Success          bool                `json:"success"`
	Provider         string              `json:"provider"`
	Subscription     WebhookSubscription `json:"subscription"`
	ServerWebhookURL string              `json:"serverWebhookUrl"`
	ChannelID        string              `json:"channelId"`
	// SingleEvents is the mode the channel was created with: false is series
	// mode, true is every occurrence. Nil when the response does not carry it
	// (unknown, not series mode).
	SingleEvents *bool `json:"singleEvents,omitempty"`
}

// UnsubscribeWebhookParams is the body for Webhooks.UnsubscribeWebhook.
// Provider and ChannelID are required.
type UnsubscribeWebhookParams struct {
	Provider  Provider `json:"provider"`
	ChannelID string   `json:"channelId"`
	// ResourceID is required by some providers (e.g. Google) to fully unsubscribe.
	ResourceID string `json:"resourceId,omitempty"`
}

// WebhookDelivery is a verified webhook delivery sent by Mobiscroll Connect to
// the project's webhook URL, as returned by Webhooks.VerifyWebhook.
type WebhookDelivery struct {
	Provider   Provider       `json:"provider"`
	UserID     string         `json:"userId"`
	CalendarID string         `json:"calendarId"`
	Events     []WebhookEvent `json:"events"`
	// ChangeType is "created", "updated", "deleted" or "mixed"; empty when absent.
	ChangeType string `json:"changeType,omitempty"`
	// Timestamp is the ISO 8601 time Connect processed the change.
	Timestamp string                  `json:"timestamp"`
	Metadata  WebhookDeliveryMetadata `json:"metadata"`
}

// WebhookEvent is a changed event in a WebhookDelivery: the usual
// CalendarEvent fields plus the kind of change.
//
// Deliveries carry conference as an object; VerifyWebhook converts it, so
// Conference is the join URL and ConferenceData the REST shape, as in
// CalendarEvent. Deleted Microsoft, Apple and CalDAV events arrive as
// placeholders without Original (and, in deliveries sent before Connect 1.6.1,
// without CalendarID); rely only on ID, Provider, CalendarID and ChangeType for
// a deleted event. A series master has Recurrence, as in a list with
// SingleEvents false; a deleted master has none.
type WebhookEvent struct {
	CalendarEvent
	// ChangeType is "created", "updated" or "deleted".
	ChangeType string `json:"changeType,omitempty"`
}

// WebhookDeliveryMetadata describes the subscription channel and batch of a
// WebhookDelivery.
type WebhookDeliveryMetadata struct {
	ChannelID     string `json:"channelId"`
	EventCount    int    `json:"eventCount"`
	IsInitialSync bool   `json:"isInitialSync,omitempty"`
}

// UnsubscribeWebhookResponse is the result of Webhooks.UnsubscribeWebhook.
// Success is true even when the provider-side subscription had already
// expired — check Message for details in that case. Treat a 200 response as
// final regardless of Message.
type UnsubscribeWebhookResponse struct {
	Success bool   `json:"success"`
	Message string `json:"message,omitempty"`
}
