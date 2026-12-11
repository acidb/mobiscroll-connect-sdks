import json
from urllib.parse import parse_qs, urlparse

import httpx
import pytest
import respx

from mobiscroll_connect import (
    AuthenticationError,
    CalendarPermissionError,
    EventRecurrence,
    MobiscrollConnectClient,
    ServerError,
    TokenResponse,
    ValidationError,
)


@pytest.fixture
def client():
    c = MobiscrollConnectClient(
        client_id="cid", client_secret="csecret", redirect_uri="https://app/cb"
    )
    c.auth.set_credentials(TokenResponse(access_token="t", refresh_token="r"))
    yield c
    c.close()


@respx.mock
def test_events_list_basic(client):
    respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(200, json={
            "events": [
                {"provider": "google", "id": "1", "calendarId": "primary", "title": "A"}
            ],
            "nextPageToken": "page-2",
        })
    )
    r = client.events.list()
    assert len(r) == 1
    assert r.events[0].title == "A"
    assert r.has_more is True


@respx.mock
def test_events_list_passes_query(client):
    route = respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(200, json={"events": []})
    )
    client.events.list(
        start="2024-01-01T00:00:00Z",
        end="2024-01-31T00:00:00Z",
        calendar_ids={"google": ["primary"]},
        page_size=50,
        single_events=True,
    )
    params = parse_qs(urlparse(str(route.calls.last.request.url)).query)
    assert params["start"] == ["2024-01-01T00:00:00Z"]
    assert params["pageSize"] == ["50"]
    assert params["singleEvents"] == ["true"]


@respx.mock
def test_events_list_validation_error(client):
    respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(400, json={"message": "bad", "details": {"start": ["x"]}})
    )
    with pytest.raises(ValidationError) as exc_info:
        client.events.list()
    assert exc_info.value.details == {"start": ["x"]}


@respx.mock
def test_iter_all_follows_pagination(client):
    respx.get("https://connect.mobiscroll.com/api/events").mock(
        side_effect=[
            httpx.Response(200, json={
                "events": [{"provider": "google", "id": "1", "calendarId": "primary"}],
                "nextPageToken": "p2",
            }),
            httpx.Response(200, json={
                "events": [{"provider": "google", "id": "2", "calendarId": "primary"}],
            }),
        ]
    )
    ids = [e.id for e in client.events.iter_all()]
    assert ids == ["1", "2"]


EVENT_RESPONSE = {
    "provider": "google", "id": "evt-1", "calendarId": "primary", "title": "x",
    "start": "2024-06-15T10:00:00.000Z", "end": "2024-06-15T11:00:00.000Z", "allDay": False,
    "conference": "https://meet.google.com/abc-defg-hij",
    "conferenceData": {"provider": "hangoutsMeet", "conferenceId": "abc-defg-hij"},
}


@respx.mock
def test_create_event(client):
    route = respx.post("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(201, json=EVENT_RESPONSE)
    )
    e = client.events.create({
        "provider": "google",
        "calendar_id": "primary",
        "title": "x",
        "start": "2024-06-15T10:00:00Z",
        "end": "2024-06-15T11:00:00Z",
    })
    assert e.id == "evt-1"
    assert e.conference == "https://meet.google.com/abc-defg-hij"
    body = route.calls.last.request.read().decode()
    assert "calendarId" in body
    assert "calendar_id" not in body


@respx.mock
def test_update_event_returns_the_bare_event(client):
    respx.put("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(200, json={**EVENT_RESPONSE, "title": "y"})
    )
    e = client.events.update({
        "provider": "google", "calendar_id": "primary", "event_id": "evt-1", "title": "y",
    })
    assert e.id == "evt-1"
    assert e.title == "y"


@respx.mock
def test_create_event_accepts_an_event_envelope(client):
    respx.post("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(201, json={"event": EVENT_RESPONSE})
    )
    e = client.events.create({
        "provider": "google", "calendar_id": "primary", "title": "x",
        "start": "2024-06-15T10:00:00Z", "end": "2024-06-15T11:00:00Z",
    })
    assert e.id == "evt-1"


@respx.mock
def test_create_missing_event_raises(client):
    respx.post("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(200, json={"message": "boom"})
    )
    with pytest.raises(ServerError):
        client.events.create({
            "provider": "google", "calendar_id": "primary", "title": "x",
            "start": "2024-06-15T10:00:00Z", "end": "2024-06-15T11:00:00Z",
        })


@respx.mock
def test_create_failure_raises_validation_error(client):
    respx.post("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(400, json={"message": "Missing required fields: calendarId, title, start, end"})
    )
    with pytest.raises(ValidationError, match="Missing required fields"):
        client.events.create({
            "provider": "google", "calendar_id": "primary", "title": "x",
            "start": "2024-06-15T10:00:00Z", "end": "2024-06-15T11:00:00Z",
        })


@respx.mock
def test_delete_event(client):
    route = respx.delete("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(204)
    )
    assert client.events.delete({
        "provider": "google", "calendar_id": "primary", "event_id": "evt-1",
    }) is None
    params = parse_qs(urlparse(str(route.calls.last.request.url)).query)
    assert params["calendarId"] == ["primary"]
    assert params["eventId"] == ["evt-1"]


@respx.mock
def test_delete_failure_raises(client):
    respx.delete("https://connect.mobiscroll.com/api/event").mock(
        return_value=httpx.Response(400, json={"message": "Event not found"})
    )
    with pytest.raises(ValidationError, match="Event not found"):
        client.events.delete({
            "provider": "google", "calendar_id": "primary", "event_id": "evt-1",
        })


def test_delete_validates_required():
    c = MobiscrollConnectClient("cid", "cs", "https://app/cb")
    c.auth.set_credentials(TokenResponse(access_token="t"))
    with pytest.raises(ValueError, match="event_id"):
        c.events.delete({"provider": "google", "calendar_id": "primary"})
    c.close()


@respx.mock
def test_events_list_event_ids_json_encoded(client):
    route = respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(200, json={"events": []})
    )
    event_ids = {
        "google": {"ana@example.com": ["abc123", "def456"]},
        "microsoft": {"AAMk": ["x1"]},
    }
    client.events.list(event_ids=event_ids)
    params = parse_qs(urlparse(str(route.calls.last.request.url)).query)
    assert json.loads(params["eventIds"][0]) == event_ids
    assert "calendarIds" not in params


@respx.mock
def test_events_list_event_ids_with_single_events_false(client):
    route = respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(200, json={"events": []})
    )
    client.events.list(
        event_ids={"google": {"ana@example.com": ["abc123"]}}, single_events=False
    )
    params = parse_qs(urlparse(str(route.calls.last.request.url)).query)
    assert params["singleEvents"] == ["false"]
    assert json.loads(params["eventIds"][0]) == {"google": {"ana@example.com": ["abc123"]}}


@respx.mock
def test_events_list_include_cancelled_sent_and_unset_not_sent(client):
    route = respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(200, json={"events": []})
    )
    client.events.list(include_cancelled=True)
    assert parse_qs(urlparse(str(route.calls.last.request.url)).query) == {
        "includeCancelled": ["true"]
    }
    client.events.list(include_cancelled=False)
    assert parse_qs(urlparse(str(route.calls.last.request.url)).query) == {
        "includeCancelled": ["false"]
    }
    client.events.list(single_events=True, include_cancelled=None, event_ids=None)
    assert parse_qs(urlparse(str(route.calls.last.request.url)).query) == {
        "singleEvents": ["true"]
    }


@respx.mock
def test_events_list_info_present_and_absent(client):
    respx.get("https://connect.mobiscroll.com/api/events").mock(
        side_effect=[
            httpx.Response(200, json={
                "events": [],
                "info": {"google": "No connected account can read calendar ana@example.com"},
            }),
            httpx.Response(200, json={"events": []}),
        ]
    )
    with_info = client.events.list(event_ids={"google": {"ana@example.com": ["abc123"]}})
    assert with_info.info == {"google": "No connected account can read calendar ana@example.com"}
    assert client.events.list().info is None


@respx.mock
def test_events_list_event_ids_free_busy_403_is_authentication_error(client):
    respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(403, json={"error": "free-busy scope cannot read events"})
    )
    with pytest.raises(AuthenticationError) as excinfo:
        client.events.list(event_ids={"google": {"ana@example.com": ["abc123"]}})
    assert not isinstance(excinfo.value, CalendarPermissionError)


@respx.mock
def test_events_iter_all_passes_event_ids_and_include_cancelled(client):
    route = respx.get("https://connect.mobiscroll.com/api/events").mock(
        side_effect=[
            httpx.Response(200, json={
                "events": [{"provider": "google", "id": "1", "calendarId": "c"}],
                "nextPageToken": "p2",
            }),
            httpx.Response(200, json={
                "events": [{"provider": "google", "id": "2", "calendarId": "c"}],
            }),
        ]
    )
    ids = [e.id for e in client.events.iter_all(
        event_ids={"google": {"c": ["1", "2"]}}, include_cancelled=True
    )]
    assert ids == ["1", "2"]
    for call in route.calls:
        params = parse_qs(urlparse(str(call.request.url)).query)
        assert json.loads(params["eventIds"][0]) == {"google": {"c": ["1", "2"]}}
        assert params["includeCancelled"] == ["true"]


MASTER = {
    "provider": "microsoft", "id": "series1", "calendarId": "cal1", "title": "Standup",
    "start": "2027-03-16T08:00:00Z", "end": "2027-03-16T08:15:00Z", "allDay": False,
    "recurrence": {
        "frequency": "MONTHLY", "interval": 1, "byDay": ["TU"], "bySetPos": [-1],
        "weekStart": "MO", "exceptions": ["20270427T080000Z"], "lossy": False,
    },
}

EVENTS_URL = "https://connect.mobiscroll.com/api/event"


def _request_json(route) -> dict:
    return json.loads(route.calls.last.request.read())


@respx.mock
def test_create_sends_week_start_by_set_pos_and_ordinal_by_day(client):
    route = respx.post(EVENTS_URL).mock(return_value=httpx.Response(201, json=MASTER))
    base = {
        "provider": "google", "calendarId": "cal1", "title": "Review",
        "start": "2027-03-09T10:00:00Z", "end": "2027-03-09T11:00:00Z",
    }

    client.events.create({
        **base, "recurrence": {"frequency": "MONTHLY", "byDay": ["2TU"], "weekStart": "SU", "count": 6},
    })
    assert _request_json(route)["recurrence"] == {
        "frequency": "MONTHLY", "byDay": ["2TU"], "weekStart": "SU", "count": 6,
    }

    client.events.create({
        **base,
        "recurrence": {"frequency": "MONTHLY", "byDay": ["MO", "TU", "WE", "TH", "FR"], "bySetPos": [-1]},
    })
    assert _request_json(route)["recurrence"] == {
        "frequency": "MONTHLY", "byDay": ["MO", "TU", "WE", "TH", "FR"], "bySetPos": [-1],
    }

    client.events.create({
        **base,
        "recurrence": {"frequency": "MONTHLY", "by_day": ["MO", "TU", "WE", "TH", "FR"], "by_set_pos": [-1]},
    })
    assert _request_json(route)["recurrence"] == {
        "frequency": "MONTHLY", "byDay": ["MO", "TU", "WE", "TH", "FR"], "bySetPos": [-1],
    }


@respx.mock
def test_list_returns_the_recurrence_of_a_series_master_with_exceptions_and_lossy(client):
    occurrence = {
        "provider": "microsoft", "id": "occ1", "calendarId": "cal1", "title": "Standup",
        "start": "2027-04-27T08:00:00Z", "end": "2027-04-27T08:15:00Z", "recurringEventId": "series1",
    }
    respx.get("https://connect.mobiscroll.com/api/events").mock(
        return_value=httpx.Response(200, json={"events": [MASTER, occurrence]})
    )

    result = client.events.list(single_events=False)

    recurrence = result.events[0].recurrence
    assert recurrence is not None
    assert recurrence.frequency == "MONTHLY"
    assert recurrence.by_day == ["TU"]
    assert recurrence.by_set_pos == [-1]
    assert recurrence.week_start == "MO"
    assert recurrence.exceptions == ["20270427T080000Z"]
    assert recurrence.lossy is False
    assert result.events[1].recurrence is None
    assert result.events[1].recurring_event_id == "series1"


@respx.mock
def test_update_with_none_fields_sends_json_null_and_omitted_keys_stay_out(client):
    route = respx.put(EVENTS_URL).mock(
        return_value=httpx.Response(200, json={k: v for k, v in MASTER.items() if k != "recurrence"})
    )

    client.events.update({
        "provider": "caldav", "calendar_id": "c", "event_id": "e",
        "title": None, "description": None, "location": None, "attendees": None, "custom": None,
        "availability": None, "privacy": None, "status": None, "conference": None,
    })

    body = _request_json(route)
    for key in ("title", "description", "location", "attendees", "custom",
                "availability", "privacy", "status", "conference"):
        assert key in body and body[key] is None, key
    assert "start" not in body and "recurrence" not in body


@respx.mock
def test_update_with_recurrence_none_sends_json_null(client):
    route = respx.put(EVENTS_URL).mock(
        return_value=httpx.Response(200, json={k: v for k, v in MASTER.items() if k != "recurrence"})
    )

    updated = client.events.update({
        "provider": "microsoft", "calendar_id": "cal1", "event_id": "series1", "recurrence": None,
    })

    assert _request_json(route) == {
        "provider": "microsoft", "calendarId": "cal1", "eventId": "series1", "recurrence": None,
    }
    assert b'"recurrence":null' in route.calls.last.request.read().replace(b" ", b"")
    assert updated.recurrence is None


@respx.mock
def test_update_without_recurrence_does_not_send_it(client):
    route = respx.put(EVENTS_URL).mock(return_value=httpx.Response(200, json=MASTER))

    client.events.update({"provider": "microsoft", "calendar_id": "cal1", "event_id": "series1", "title": "y"})

    assert "recurrence" not in _request_json(route)


@respx.mock
def test_a_returned_recurrence_can_be_sent_back_on_update(client):
    route = respx.put(EVENTS_URL).mock(return_value=httpx.Response(200, json=MASTER))
    listed = EventRecurrence.from_dict(MASTER["recurrence"])

    client.events.update({
        "provider": "microsoft", "calendar_id": "cal1", "event_id": "series1", "recurrence": listed,
    })

    assert _request_json(route)["recurrence"] == MASTER["recurrence"]


@respx.mock
def test_update_following_returns_the_new_series(client):
    route = respx.put(EVENTS_URL).mock(
        return_value=httpx.Response(200, json={**MASTER, "id": "series2", "title": "Standup (new)"})
    )

    result = client.events.update({
        "provider": "microsoft", "calendar_id": "cal1", "event_id": "occurrence3",
        "recurring_event_id": "series1", "update_mode": "following", "title": "Standup (new)",
    })

    assert result.id == "series2"
    assert result.recurrence is not None
    body = _request_json(route)
    assert body["updateMode"] == "following"
    assert body["recurringEventId"] == "series1"


@respx.mock
def test_recurrence_400_maps_to_validation_error_with_reason(client):
    respx.post(EVENTS_URL).mock(
        return_value=httpx.Response(
            400, json={"message": "count and until cannot both be set", "code": "recurrence_invalid"}
        )
    )

    with pytest.raises(ValidationError) as exc_info:
        client.events.create({
            "provider": "google", "calendar_id": "cal1", "title": "x",
            "start": "2027-03-09T10:00:00Z", "end": "2027-03-09T11:00:00Z",
            "recurrence": {"frequency": "DAILY", "count": 3, "until": "20271231T235959Z"},
        })

    assert exc_info.value.reason == "recurrence_invalid"
    assert exc_info.value.code == "VALIDATION_ERROR"
    assert str(exc_info.value) == "count and until cannot both be set"
