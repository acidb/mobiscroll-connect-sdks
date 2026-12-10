"""Typed response models.

Models are frozen dataclasses (immutable, hashable, light) — no Pydantic
dependency. ``from_dict`` constructors handle the API's camelCase wire format
and tolerate missing optional fields.
"""

from __future__ import annotations

from collections.abc import Iterator, Mapping
from dataclasses import dataclass, field, fields
from datetime import datetime, timezone
from enum import Enum
from typing import Any, Literal, TypedDict


class Provider(str, Enum):
    """Supported calendar providers. Inherits from ``str`` so values
    serialize transparently into URL query strings and JSON bodies."""

    GOOGLE = "google"
    MICROSOFT = "microsoft"
    APPLE = "apple"
    CALDAV = "caldav"


def _parse_datetime(value: Any) -> datetime:
    if isinstance(value, datetime):
        return value
    if not value:
        return datetime.now(tz=timezone.utc)
    s = str(value)
    # Python <3.11 doesn't accept "Z" suffix in fromisoformat.
    if s.endswith("Z"):
        s = s[:-1] + "+00:00"
    try:
        return datetime.fromisoformat(s)
    except ValueError:
        return datetime.now(tz=timezone.utc)


def _require(data: Mapping[str, Any], key: str) -> Any:
    if key not in data or data[key] is None:
        raise ValueError(f"{key} is required")
    return data[key]


@dataclass(frozen=True)
class TokenResponse:
    """OAuth2 token bundle returned by ``/oauth/token``."""

    access_token: str
    token_type: str = "Bearer"
    expires_in: int | None = None
    refresh_token: str | None = None

    def to_dict(self) -> dict[str, Any]:
        return {
            "access_token": self.access_token,
            "token_type": self.token_type,
            "expires_in": self.expires_in,
            "refresh_token": self.refresh_token,
        }

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> TokenResponse:
        return cls(
            access_token=_require(data, "access_token"),
            token_type=data.get("token_type") or "Bearer",
            expires_in=data.get("expires_in"),
            refresh_token=data.get("refresh_token"),
        )


@dataclass(frozen=True)
class Calendar:
    """A calendar entry returned by ``GET /calendars``."""

    provider: str
    id: str
    title: str = ""
    time_zone: str = "UTC"
    color: str = ""
    description: str = ""
    original: Mapping[str, Any] = field(default_factory=dict)
    account: str = ""
    """The connected account this calendar belongs to."""
    read_only: bool = False
    """``True`` when the authenticated connection cannot write to this calendar."""

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> Calendar:
        return cls(
            provider=_require(data, "provider"),
            id=_require(data, "id"),
            title=data.get("title", ""),
            time_zone=data.get("timeZone", "UTC"),
            color=data.get("color", ""),
            description=data.get("description", ""),
            original=data.get("original", {}) or {},
            account=data.get("account") or "",
            read_only=bool(data.get("readOnly", False)),
        )


@dataclass(frozen=True)
class EventAttendee:
    email: str
    status: str | None = None
    organizer: bool | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> EventAttendee:
        return cls(
            email=_require(data, "email"),
            status=data.get("status"),
            organizer=data.get("organizer"),
        )


RecurrenceFrequency = Literal["DAILY", "WEEKLY", "MONTHLY", "YEARLY"]

RecurrenceWeekday = Literal["MO", "TU", "WE", "TH", "FR", "SA", "SU"]


class RecurrenceRule(TypedDict, total=False):
    """A recurrence rule to write, as the ``recurrence`` of ``events.create()`` and
    ``events.update()``. The keys are the API's field names; their snake_case forms (``by_set_pos``,
    ``week_start``, ...) are accepted too and sent under the API's names. Every field means what the
    same part of an RFC 5545 ``RRULE`` means, on every provider; a rule a provider cannot
    store exactly is rejected with a :class:`~mobiscroll_connect.ValidationError` whose
    ``reason`` is ``"recurrence_unsupported"``. ``frequency`` is required by the API.

    ``count``: number of occurrences, not together with ``until``. ``until``: last possible
    date-time, ``YYYYMMDDTHHMMSSZ`` in UTC, or a date, ``YYYYMMDD``, not together with
    ``count``. ``byDay``: weekday codes; in a ``MONTHLY`` or ``YEARLY`` rule a code can carry
    an ordinal, e.g. ``"2TU"`` or ``"-1FR"``. ``bySetPos``: positions that pick occurrences
    from the set the other ``by`` fields select in each period, e.g. ``[-1]`` for the last.
    ``weekStart``: the first day of the week, default ``"MO"``.
    """

    frequency: RecurrenceFrequency
    interval: int
    count: int
    until: str
    byDay: list[str]
    byMonthDay: list[int]
    byMonth: list[int]
    bySetPos: list[int]
    weekStart: RecurrenceWeekday


@dataclass(frozen=True)
class EventRecurrence:
    """The rule of a recurring series as the API returns it, on series masters (``recurrence``
    of a :class:`CalendarEvent`). Occurrences have none; their ``recurring_event_id`` names
    the series.

    It can be sent back as the ``recurrence`` of ``events.update()``: the same rule leaves
    the series and its exceptions untouched, and ``exceptions`` is ignored on write.

    ``frequency`` is ``None`` for a rule repeating more often than daily (made outside
    Connect); ``lossy`` is then ``True``.

    ``exceptions``: the original start of every deleted or changed occurrence of the whole
    series, ``YYYYMMDDTHHMMSSZ`` in UTC (UTC midnight for an all-day series), ascending, kept
    as the strings the API sends; ``[]`` when there are none.

    ``lossy``: ``True`` when the provider's rule has a part no field describes (the full
    rule is in the event's ``original``), or when ``exceptions`` may be incomplete because
    the series could not be read. Updating with a recurrence whose ``lossy`` is ``True`` is
    rejected with a :class:`~mobiscroll_connect.ValidationError`.
    """

    frequency: str | None = None
    interval: int | None = None
    count: int | None = None
    until: str | None = None
    by_day: list[str] | None = None
    by_month_day: list[int] | None = None
    by_month: list[int] | None = None
    by_set_pos: list[int] | None = None
    week_start: str | None = None
    exceptions: list[str] = field(default_factory=list)
    lossy: bool = False

    def to_dict(self) -> dict[str, Any]:
        """The rule in the API's wire format; fields that are ``None`` are left out."""
        wire = {
            "frequency": self.frequency,
            "interval": self.interval,
            "count": self.count,
            "until": self.until,
            "byDay": self.by_day,
            "byMonthDay": self.by_month_day,
            "byMonth": self.by_month,
            "bySetPos": self.by_set_pos,
            "weekStart": self.week_start,
        }
        out = {k: v for k, v in wire.items() if v is not None}
        out["exceptions"] = list(self.exceptions)
        out["lossy"] = self.lossy
        return out

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> EventRecurrence:
        def _list(key: str) -> list[Any] | None:
            raw = data.get(key)
            return list(raw) if isinstance(raw, list) else None

        exceptions = _list("exceptions")
        return cls(
            frequency=data.get("frequency"),
            interval=data.get("interval"),
            count=data.get("count"),
            until=data.get("until"),
            by_day=_list("byDay"),
            by_month_day=_list("byMonthDay"),
            by_month=_list("byMonth"),
            by_set_pos=_list("bySetPos"),
            week_start=data.get("weekStart"),
            exceptions=[str(e) for e in exceptions] if exceptions is not None else [],
            lossy=bool(data.get("lossy", False)),
        )


@dataclass(frozen=True)
class CalendarEvent:
    """An event from any calendar provider.

    ``recurring_event_id`` is set on an occurrence: the ID of its series. ``recurrence`` is
    set on a series master: its rule, with ``exceptions`` and ``lossy``. Masters come from
    lists with ``single_events=False``, ``event_ids`` lookups with ``single_events=False``,
    ``events.create()``, ``events.update()`` and webhook deliveries. With
    ``update_mode="following"`` on an occurrence, ``events.update()`` returns the new series,
    which has a new ID.
    """

    provider: str
    id: str
    calendar_id: str
    title: str
    start: datetime
    end: datetime
    all_day: bool = False
    recurring_event_id: str | None = None
    color: str | None = None
    location: str | None = None
    attendees: list[EventAttendee] | None = None
    custom: Mapping[str, Any] | None = None
    conference: str | None = None
    availability: str | None = None
    privacy: str | None = None
    status: str | None = None
    link: str | None = None
    original: Mapping[str, Any] = field(default_factory=dict)
    description: str | None = None
    conference_data: Mapping[str, Any] | None = None
    last_modified: str | None = None
    recurrence: EventRecurrence | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> CalendarEvent:
        attendees_raw = data.get("attendees")
        attendees: list[EventAttendee] | None = None
        if isinstance(attendees_raw, list):
            attendees = [
                EventAttendee.from_dict(a) if isinstance(a, Mapping) else EventAttendee(email=str(a))
                for a in attendees_raw
            ]

        recurrence_raw = data.get("recurrence")

        return cls(
            provider=_require(data, "provider"),
            id=_require(data, "id"),
            calendar_id=_require(data, "calendarId"),
            title=data.get("title", ""),
            start=_parse_datetime(data.get("start")),
            end=_parse_datetime(data.get("end")),
            all_day=bool(data.get("allDay", False)),
            recurring_event_id=data.get("recurringEventId"),
            color=data.get("color"),
            location=data.get("location"),
            attendees=attendees,
            custom=data.get("custom"),
            conference=data.get("conference"),
            availability=data.get("availability"),
            privacy=data.get("privacy"),
            status=data.get("status"),
            link=data.get("link"),
            original=data.get("original", {}) or {},
            description=data.get("description"),
            conference_data=data.get("conferenceData"),
            last_modified=data.get("lastModified"),
            recurrence=EventRecurrence.from_dict(recurrence_raw)
            if isinstance(recurrence_raw, Mapping)
            else None,
        )


@dataclass(frozen=True)
class EventsListResponse:
    """Paginated events response.

    Iterate ``events`` directly, then call ``client.events.list(next_page_token=...)``
    to fetch the next page if ``next_page_token`` is set.

    ``info`` maps each provider queried for the page to a message: whether it returned
    events, or its error. With ``event_ids``, a calendar no connected account can read is
    its provider's error (that calendar's ids are then left out of ``events``). Connect
    sends it in every response from 1.8.0 on; ``None`` when absent (an older server).
    """

    events: list[CalendarEvent]
    page_size: int | None = None
    next_page_token: str | None = None
    info: dict[str, str] | None = None

    def __iter__(self) -> Iterator[CalendarEvent]:
        return iter(self.events)

    def __len__(self) -> int:
        return len(self.events)

    @property
    def has_more(self) -> bool:
        return bool(self.next_page_token)

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> EventsListResponse:
        events_raw = data.get("events", []) or []
        info_raw = data.get("info")
        return cls(
            events=[CalendarEvent.from_dict(e) for e in events_raw],
            page_size=data.get("pageSize"),
            next_page_token=data.get("nextPageToken"),
            info={str(k): str(v) for k, v in info_raw.items()}
            if isinstance(info_raw, Mapping)
            else None,
        )


@dataclass(frozen=True)
class ConnectedAccount:
    """One connected calendar account.

    ``granted_scopes`` are the scopes the provider actually granted, which are not
    necessarily the ones Connect asked for: Google's consent screen lets the user untick
    the calendar permission and still complete sign-in.

    ``calendar_permission_granted`` is ``False`` for exactly those accounts — connected,
    but no calendars can be read from them until the user reconnects and allows access.
    It is ``None`` when the question does not apply (Apple and CalDav authenticate with a
    username and app password) or no scopes were recorded for the account.

    ``sync_state`` answers a different question: whether the stored credentials still
    work. It is ``"reauth_required"`` once the provider has rejected them, and
    ``"active"`` otherwise. ``calendar_permission_granted`` records what was agreed at
    consent time and never changes afterwards, so it cannot report a revoked grant.
    Neither can be repaired server-side — the user must run the connect flow again.

    ``sync_state`` is ``"mailbox_unavailable"`` (Microsoft only, from Connect 1.7.1) when
    the account signed in but has no mailbox Microsoft will serve, for example a work
    account without an Exchange Online licence, so it lists no calendars. Reconnecting
    does not help: the user's IT admin has to give the account a mailbox. It returns to
    ``"active"`` once the account's calendars can be listed.
    """

    id: str
    display: str | None = None
    granted_scopes: list[str] = field(default_factory=list)
    calendar_permission_granted: bool | None = None
    sync_state: str = "active"
    sync_state_updated_at: str | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> ConnectedAccount:
        return cls(
            id=_require(data, "id"),
            display=data.get("display"),
            granted_scopes=[str(s) for s in (data.get("grantedScopes") or [])],
            calendar_permission_granted=data.get("calendarPermissionGranted"),
            sync_state=data.get("syncState") or "active",
            sync_state_updated_at=data.get("syncStateUpdatedAt"),
        )


@dataclass(frozen=True)
class ConnectionStatusResponse:
    connections: dict[str, list[ConnectedAccount]]
    limit_reached: bool = False

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> ConnectionStatusResponse:
        raw: Mapping[str, Any] = data.get("connections", {}) or {}
        connections: dict[str, list[ConnectedAccount]] = {}
        for provider, accounts in raw.items():
            connections[provider] = [
                ConnectedAccount.from_dict(a) if isinstance(a, Mapping) else ConnectedAccount(id=str(a))
                for a in (accounts or [])
            ]
        return cls(
            connections=connections,
            limit_reached=bool(data.get("limitReached", False)),
        )


@dataclass(frozen=True)
class DisconnectResponse:
    success: bool
    message: str | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> DisconnectResponse:
        return cls(
            success=bool(data.get("success", False)),
            message=data.get("message"),
        )


@dataclass(frozen=True)
class RevokeResponse:
    success: bool

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> RevokeResponse:
        return cls(success=bool(data.get("success", False)))


@dataclass(frozen=True)
class WebhookSubscription:
    """The provider-side subscription created by ``POST /subscribe-webhook``."""

    channel_id: str
    resource_id: str | None = None
    expiration: str | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> WebhookSubscription:
        return cls(
            channel_id=_require(data, "channelId"),
            resource_id=data.get("resourceId"),
            expiration=data.get("expiration"),
        )


@dataclass(frozen=True)
class SubscribeWebhookResponse:
    """Response from ``POST /subscribe-webhook``.

    ``single_events`` is the mode the channel was created with: ``False`` is series mode,
    ``True`` is every occurrence. It is ``None`` when the response does not carry it, which
    means unknown, not series mode.
    """

    success: bool
    provider: str
    subscription: WebhookSubscription
    server_webhook_url: str
    channel_id: str
    single_events: bool | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> SubscribeWebhookResponse:
        subscription_raw = data.get("subscription")
        single_events = data.get("singleEvents")
        return cls(
            success=bool(data.get("success", False)),
            provider=data.get("provider", ""),
            subscription=WebhookSubscription.from_dict(
                subscription_raw if isinstance(subscription_raw, Mapping) else {}
            ),
            server_webhook_url=data.get("serverWebhookUrl", ""),
            channel_id=data.get("channelId", ""),
            single_events=single_events if isinstance(single_events, bool) else None,
        )


@dataclass(frozen=True)
class UnsubscribeWebhookResponse:
    """Response from ``POST /unsubscribe-webhook``.

    ``success`` is ``True`` even when the provider-side unsubscribe itself failed
    (e.g. an already-expired subscription) — the server removes its local mapping
    regardless and explains the situation in ``message``. Treat a 200 response as
    final either way.
    """

    success: bool
    message: str | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> UnsubscribeWebhookResponse:
        return cls(
            success=bool(data.get("success", False)),
            message=data.get("message"),
        )


@dataclass(frozen=True)
class WebhookEvent(CalendarEvent):
    """A changed event inside a :class:`WebhookDelivery`.

    ``change_type`` is ``"created"``, ``"updated"`` or ``"deleted"``. ``provider`` and
    ``calendar_id`` fall back to the delivery's own when the event omits them, as deleted
    Microsoft, Apple and CalDAV events do in deliveries sent before Connect 1.6.1; rely only
    on ``id``, ``provider``, ``calendar_id`` and ``change_type`` for a deleted event.

    ``conference`` is whatever the delivery carried, unchanged. Deliveries send an object
    (``url``, ``provider``, ``meetingProvider``, ``data``, with the wire keys as sent) where
    ``events.list()`` returns the join URL as a string, and it is ``None`` when the delivery
    omits it or sends null.

    A series master has ``recurrence``, as in ``events.list()``; a deleted master has none.
    """

    conference: Mapping[str, Any] | None = None  # type: ignore[assignment]
    change_type: str | None = None

    @classmethod
    def from_dict(
        cls,
        data: Mapping[str, Any],
        *,
        provider: str = "",
        calendar_id: str = "",
    ) -> WebhookEvent:
        merged = dict(data)
        for key, fallback in (("provider", provider), ("calendarId", calendar_id), ("id", "")):
            if merged.get(key) is None:
                merged[key] = fallback
        event = CalendarEvent.from_dict(merged)
        return cls(
            **{f.name: getattr(event, f.name) for f in fields(CalendarEvent)},
            change_type=data.get("changeType"),
        )


@dataclass(frozen=True)
class WebhookDeliveryMetadata:
    channel_id: str = ""
    event_count: int = 0
    is_initial_sync: bool | None = None

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> WebhookDeliveryMetadata:
        return cls(
            channel_id=data.get("channelId") or "",
            event_count=int(data.get("eventCount") or 0),
            is_initial_sync=data.get("isInitialSync"),
        )


@dataclass(frozen=True)
class WebhookDelivery:
    """A verified webhook delivery sent by Mobiscroll Connect to the project's webhook URL.

    ``change_type`` is ``"created"``, ``"updated"``, ``"deleted"`` or ``"mixed"`` when
    present. ``timestamp`` is the ISO 8601 time Connect processed the change.
    """

    provider: str
    user_id: str
    calendar_id: str
    events: list[WebhookEvent] = field(default_factory=list)
    change_type: str | None = None
    timestamp: str = ""
    metadata: WebhookDeliveryMetadata = field(default_factory=WebhookDeliveryMetadata)

    @classmethod
    def from_dict(cls, data: Mapping[str, Any]) -> WebhookDelivery:
        provider = data.get("provider") or ""
        calendar_id = data.get("calendarId") or ""
        events_raw = data.get("events") or []
        metadata_raw = data.get("metadata")
        return cls(
            provider=provider,
            user_id=data.get("userId") or "",
            calendar_id=calendar_id,
            events=[
                WebhookEvent.from_dict(e, provider=provider, calendar_id=calendar_id)
                for e in events_raw
                if isinstance(e, Mapping)
            ],
            change_type=data.get("changeType"),
            timestamp=data.get("timestamp") or "",
            metadata=WebhookDeliveryMetadata.from_dict(
                metadata_raw if isinstance(metadata_raw, Mapping) else {}
            ),
        )
