"""Pure functions that build request payloads / queries from caller input.

Kept separate from the API client so they can be unit-tested in isolation and
reused by both the sync and async resources.
"""

from __future__ import annotations

import json
from collections.abc import Iterable, Mapping
from datetime import datetime, timezone
from typing import Any, Union

from ..models import EventRecurrence

DateLike = Union[datetime, str]

_LIST_QUERY_KEYS_PASSTHROUGH = ("provider", "calendarId", "eventId", "recurringEventId", "deleteMode")

_RECURRENCE_SNAKE_TO_CAMEL = {
    "by_day": "byDay",
    "by_month_day": "byMonthDay",
    "by_month": "byMonth",
    "by_set_pos": "bySetPos",
    "week_start": "weekStart",
}


def format_datetime(value: DateLike) -> str:
    """Convert to ISO 8601 with a ``Z`` suffix when UTC. String input is passed through."""
    if isinstance(value, datetime):
        if value.tzinfo is None:
            value = value.replace(tzinfo=timezone.utc)
        iso = value.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
        return iso
    return str(value)


def build_list_events_query(
    *,
    start: DateLike | None = None,
    end: DateLike | None = None,
    calendar_ids: Mapping[str, Iterable[str]] | None = None,
    page_size: int | None = None,
    next_page_token: str | None = None,
    single_events: bool | None = None,
    include_cancelled: bool | None = None,
    event_ids: Mapping[str, Mapping[str, Iterable[str]]] | None = None,
) -> dict[str, str]:
    """Build the query string for ``GET /events``. All values are stringified."""
    query: dict[str, str] = {}

    if start is not None:
        query["start"] = format_datetime(start)
    if end is not None:
        query["end"] = format_datetime(end)
    if calendar_ids is not None:
        # Convert iterables to lists so json.dumps emits arrays.
        normalized = {k: list(v) for k, v in calendar_ids.items()}
        query["calendarIds"] = json.dumps(normalized, separators=(",", ":"))
    if page_size is not None:
        query["pageSize"] = str(min(int(page_size), 1000))
    if next_page_token is not None:
        query["nextPageToken"] = str(next_page_token)
    if single_events is not None:
        # API expects string booleans in query string.
        query["singleEvents"] = "true" if single_events else "false"
    if include_cancelled is not None:
        query["includeCancelled"] = "true" if include_cancelled else "false"
    if event_ids is not None:
        normalized_ids = {
            provider: {calendar_id: list(ids) for calendar_id, ids in calendars.items()}
            for provider, calendars in event_ids.items()
        }
        query["eventIds"] = json.dumps(normalized_ids, separators=(",", ":"))

    return query


def build_event_payload(event: Mapping[str, Any]) -> dict[str, Any]:
    """Normalize a snake_case-friendly event dict into the API's camelCase shape.

    Accepts both wire-format keys (``calendarId``, ``allDay``) and Pythonic ones
    (``calendar_id``, ``all_day``). Datetime fields are formatted to ISO 8601.

    ``recurrence`` is a dict with the API's field names (``bySetPos``) or their snake_case
    forms (``by_set_pos``), or an :class:`~mobiscroll_connect.EventRecurrence` returned by the
    API; both are sent in the wire format. When a dict has both forms of a field, the API's
    name wins. A ``recurrence`` of ``None`` that is present stays in the payload and is sent
    as JSON ``null``, which the API treats like an absent ``recurrence`` (the rule is kept).
    """
    snake_to_camel = {
        "calendar_id": "calendarId",
        "event_id": "eventId",
        "recurring_event_id": "recurringEventId",
        "update_mode": "updateMode",
        "delete_mode": "deleteMode",
        "all_day": "allDay",
        "conference_data": "conferenceData",
    }

    payload: dict[str, Any] = {}
    for key, value in event.items():
        out_key = snake_to_camel.get(key, key)
        if out_key in ("start", "end") and value is not None:
            payload[out_key] = format_datetime(value)
        elif out_key == "recurrence" and isinstance(value, EventRecurrence):
            payload[out_key] = value.to_dict()
        elif out_key == "recurrence" and isinstance(value, Mapping):
            payload[out_key] = build_recurrence_payload(value)
        else:
            payload[out_key] = value

    return payload


def build_recurrence_payload(rule: Mapping[str, Any]) -> dict[str, Any]:
    """Map the snake_case keys of a recurrence dict to the API's names; other keys pass through.

    A key given in both forms keeps the value under the API's name.
    """
    out: dict[str, Any] = {}
    for key, value in rule.items():
        wire_key = _RECURRENCE_SNAKE_TO_CAMEL.get(key)
        if wire_key is None:
            out[key] = value
        elif wire_key not in rule:
            out[wire_key] = value
    return out


def build_delete_query(params: Mapping[str, Any]) -> dict[str, str]:
    """Build the query string for ``DELETE /event``. Validates required keys."""
    payload = build_event_payload(params)
    query: dict[str, str] = {}
    for key in _LIST_QUERY_KEYS_PASSTHROUGH:
        value = payload.get(key)
        if value is not None and value != "":
            query[key] = str(value)

    snake_for_error = {"provider": "provider", "calendarId": "calendar_id", "eventId": "event_id"}
    for required in ("provider", "calendarId", "eventId"):
        if required not in query:
            raise ValueError(f"{snake_for_error[required]} is required for event deletion")

    return query
