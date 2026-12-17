from datetime import datetime, timezone

import pytest

from mobiscroll_connect.models import (
    Calendar,
    CalendarEvent,
    ConnectionStatusResponse,
    DisconnectResponse,
    EventRecurrence,
    EventsListResponse,
    SubscribeWebhookResponse,
    TokenResponse,
    WebhookDelivery,
)


class TestTokenResponse:
    def test_from_dict_minimal(self):
        t = TokenResponse.from_dict({"access_token": "x"})
        assert t.access_token == "x"
        assert t.token_type == "Bearer"
        assert t.refresh_token is None

    def test_from_dict_full(self):
        t = TokenResponse.from_dict(
            {"access_token": "a", "token_type": "Bearer", "expires_in": 3600, "refresh_token": "r"}
        )
        assert t.expires_in == 3600
        assert t.refresh_token == "r"

    def test_from_dict_missing_required(self):
        with pytest.raises(ValueError, match="access_token"):
            TokenResponse.from_dict({})

    def test_to_dict_roundtrip(self):
        t = TokenResponse(access_token="a", refresh_token="r")
        assert t.to_dict()["access_token"] == "a"


class TestCalendar:
    def test_from_dict(self):
        c = Calendar.from_dict(
            {"provider": "google", "id": "primary", "title": "My calendar", "timeZone": "UTC"}
        )
        assert c.provider == "google"
        assert c.time_zone == "UTC"

    def test_required_fields(self):
        with pytest.raises(ValueError):
            Calendar.from_dict({})


class TestCalendarEvent:
    def test_basic(self):
        e = CalendarEvent.from_dict({
            "provider": "google",
            "id": "evt-1",
            "calendarId": "primary",
            "title": "Meeting",
            "start": "2024-06-15T10:00:00Z",
            "end": "2024-06-15T11:00:00Z",
            "allDay": False,
        })
        assert e.calendar_id == "primary"
        assert e.start == datetime(2024, 6, 15, 10, 0, 0, tzinfo=timezone.utc)
        assert e.all_day is False

    def test_attendees(self):
        e = CalendarEvent.from_dict({
            "provider": "google",
            "id": "1",
            "calendarId": "primary",
            "attendees": [{"email": "a@b", "status": "accepted"}],
        })
        assert e.attendees is not None
        assert e.attendees[0].email == "a@b"

    def test_description_conference_data_and_last_modified(self):
        e = CalendarEvent.from_dict({
            "provider": "google",
            "id": "1",
            "calendarId": "primary",
            "description": "Weekly team sync",
            "conference": "https://meet.google.com/abc-defg-hij",
            "conferenceData": {"provider": "google-meet", "conferenceId": "abc-defg-hij"},
            "lastModified": "2026-03-10T13:36:08.000Z",
        })
        assert e.description == "Weekly team sync"
        assert e.conference_data is not None
        assert e.conference_data["provider"] == "google-meet"
        assert e.last_modified == "2026-03-10T13:36:08.000Z"

    def test_optional_extras_default_to_none(self):
        e = CalendarEvent.from_dict({"provider": "google", "id": "1", "calendarId": "primary"})
        assert e.description is None
        assert e.conference_data is None
        assert e.last_modified is None


RECURRENCE_WIRE = {
    "frequency": "MONTHLY", "interval": 2, "byDay": ["2TU"], "bySetPos": [1], "weekStart": "SU",
    "exceptions": ["20270427T080000Z"], "lossy": False,
}


class TestEventRecurrence:
    def test_from_dict_keeps_exceptions_as_strings(self):
        r = EventRecurrence.from_dict(RECURRENCE_WIRE)
        assert r.frequency == "MONTHLY"
        assert r.interval == 2
        assert r.by_day == ["2TU"]
        assert r.by_set_pos == [1]
        assert r.week_start == "SU"
        assert r.exceptions == ["20270427T080000Z"]
        assert r.lossy is False

    def test_frequency_is_optional_and_unknown_fields_are_tolerated(self):
        r = EventRecurrence.from_dict({"interval": 1, "lossy": True, "somethingNew": 1})
        assert r.frequency is None
        assert r.exceptions == []
        assert r.lossy is True

    def test_to_dict_round_trips_the_wire_format(self):
        assert EventRecurrence.from_dict(RECURRENCE_WIRE).to_dict() == RECURRENCE_WIRE

    def test_event_without_recurrence_has_none(self):
        e = CalendarEvent.from_dict({"provider": "google", "id": "1", "calendarId": "primary"})
        assert e.recurrence is None

    def test_webhook_master_has_recurrence_and_deleted_master_none(self):
        delivery = WebhookDelivery.from_dict({
            "provider": "microsoft", "userId": "u", "calendarId": "cal1",
            "events": [
                {"id": "s1", "title": "Standup", "changeType": "updated", "recurrence": RECURRENCE_WIRE},
                {"id": "s2", "changeType": "deleted"},
            ],
        })
        master, deleted = delivery.events
        assert master.recurrence is not None
        assert master.recurrence.exceptions == ["20270427T080000Z"]
        assert deleted.recurrence is None


class TestEventsListResponse:
    def test_iter_and_len(self):
        r = EventsListResponse.from_dict({
            "events": [
                {"provider": "google", "id": "1", "calendarId": "primary"},
                {"provider": "google", "id": "2", "calendarId": "primary"},
            ],
            "nextPageToken": "next",
        })
        assert len(r) == 2
        assert r.has_more is True
        assert [e.id for e in r] == ["1", "2"]

    def test_empty(self):
        r = EventsListResponse.from_dict({})
        assert len(r) == 0
        assert r.has_more is False

    def test_ignores_fields_this_sdk_version_does_not_know(self):
        r = EventsListResponse.from_dict({
            "events": [
                {"provider": "zoho", "id": "1", "calendarId": "primary", "futureField": "x"},
            ],
            "pageSize": 1,
            "futureListField": 5,
        })
        assert [(e.id, e.provider) for e in r] == [("1", "zoho")]

    def test_info_present(self):
        r = EventsListResponse.from_dict({
            "events": [],
            "info": {"google": "No connected account can read calendar ana@example.com"},
        })
        assert r.info == {"google": "No connected account can read calendar ana@example.com"}

    def test_info_absent_or_null_is_none(self):
        assert EventsListResponse.from_dict({"events": []}).info is None
        assert EventsListResponse.from_dict({"events": [], "info": None}).info is None


BODY = {
    "success": True,
    "provider": "google",
    "subscription": {"channelId": "chan-1", "resourceId": "res-1"},
    "serverWebhookUrl": "https://connect.mobiscroll.com/api/webhook-callback",
    "channelId": "chan-1",
}


class TestSubscribeWebhookResponse:
    def test_single_events_false_and_true_read(self):
        off = SubscribeWebhookResponse.from_dict({**BODY, "singleEvents": False})
        on = SubscribeWebhookResponse.from_dict({**BODY, "singleEvents": True})
        assert off.single_events is False
        assert on.single_events is True

    def test_single_events_absent_is_none_not_false(self):
        r = SubscribeWebhookResponse.from_dict(BODY)
        assert r.single_events is None


class TestConnectionStatusResponse:
    def test_from_dict(self):
        r = ConnectionStatusResponse.from_dict({
            "connections": {
                "google": [{"id": "user@gmail.com", "display": "User"}],
                "microsoft": [],
            },
            "limitReached": True,
        })
        assert r.connections["google"][0].id == "user@gmail.com"
        assert r.connections["microsoft"] == []
        assert r.limit_reached is True


class TestDisconnectResponse:
    def test_from_dict(self):
        r = DisconnectResponse.from_dict({"success": True})
        assert r.success is True
        assert r.message is None
