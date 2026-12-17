#!/usr/bin/env python3
"""IMP-13 (1.8.0) live check for the Python SDK: ``events.update`` with ``None`` removes the value of a field.

Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
  1. events.create with title, description, location, custom, availability, privacy, status and conference set
  2. events.update with only a new title        -> every other field keeps its value
  3. events.update with None on the nine fields  -> the values are removed / reset (the same call worked in 1.7.x)
  4. events.delete, then a read that must not find the event
Each step is read back with events.list. The event is deleted even when a check fails.

Usage (Python 3.9+, SDK installed with `pip install -e sdks/python`):
  CONNECT_TOKEN=<token> python scripts/imp13/python.py --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
The token is read from the environment, never printed or written. Hosts other than localhost are refused.
Not checked here: the provider's own app, attendees (none on the event).
"""
import json
import os
import re
import sys
import time
from datetime import datetime

from mobiscroll_connect import MobiscrollConnectClient, TokenResponse

args = sys.argv[1:]


def opt(name, default=None):
    for a in args:
        if a.startswith(f"--{name}="):
            return a[len(name) + 3:]
    return default


def die(msg):
    print(msg, file=sys.stderr)
    sys.exit(2)


token = os.environ.get("CONNECT_TOKEN")
calendar = opt("calendar")
base = opt("base", "http://localhost:3000/api").rstrip("/")
provider = opt("provider", "caldav")
if not token:
    die("Set CONNECT_TOKEN in the environment.")
if not calendar:
    die("--calendar=<calendarId> is required.")
if not re.match(r"^https?://(localhost|127\.0\.0\.1)(:\d+)?(/|$)", base):
    die(f"Refusing {base}: only localhost.")

client = MobiscrollConnectClient("imp13", "imp13", "http://localhost/cb", base_url=base)
client.set_credentials(TokenResponse(access_token=token, token_type="Bearer", expires_in=3600))

RUN = format(int(time.time() * 1000), "x")
TITLE = f"zz-sdk-python {RUN}"
WINDOW = {"start": "2027-02-20T00:00:00Z", "end": "2027-05-01T00:00:00Z"}


def iso(v):
    return v.isoformat() if isinstance(v, datetime) else (str(v) if v else None)


def snap(e):
    if e is None:
        return None
    return {
        "title": e.title or None, "description": e.description or None, "location": e.location or None,
        "start": iso(e.start), "end": iso(e.end),
        "custom": json.dumps(dict(sorted(e.custom.items())), separators=(",", ":")) if e.custom else None,
        "availability": e.availability, "privacy": e.privacy, "status": e.status,
        "conference": e.conference or (e.conference_data or {}).get("url") or None,
    }


def read(event_id):
    r = client.events.list(**WINDOW, calendar_ids={provider: [calendar]}, single_events=False, page_size=100)
    return snap(next((e for e in r.events if e.id == event_id), None))


fails = 0


def check(name, got, want):
    global fails
    ok = got == want
    if not ok:
        fails += 1
    print(f"  {'ok  ' if ok else 'FAIL'} {name:<14} {got if got is not None else '-'}" + ("" if ok else f"   (expected {want if want is not None else '-'})"))


event_id = None
try:
    created = client.events.create({
        "provider": provider, "calendar_id": calendar, "title": TITLE, "description": "zz description",
        "location": "zz location", "start": "2027-03-01T10:00:00Z", "end": "2027-03-01T11:00:00Z",
        "custom": {"k1": "one", "k2": "two"}, "availability": "free", "privacy": "private", "status": "tentative",
        "conference": "https://example.com/zz-conn-meeting",
    })
    event_id = created.id
    before = read(event_id)
    print(f"created {event_id}")

    print("\nupdate with only a new title: every other field keeps its value")
    client.events.update({"provider": provider, "calendar_id": calendar, "event_id": event_id, "title": TITLE + " renamed"})
    kept = read(event_id)
    check("title", kept["title"], TITLE + " renamed")
    for f in [k for k in before if k != "title"]:
        check(f, kept[f], before[f])

    print("\nupdate with None on title, description, location, attendees, custom, availability, privacy, status, conference")
    client.events.update({
        "provider": provider, "calendar_id": calendar, "event_id": event_id,
        "title": None, "description": None, "location": None, "attendees": None, "custom": None,
        "availability": None, "privacy": None, "status": None, "conference": None,
    })
    after = read(event_id)
    check("title", after["title"], None)
    check("description", after["description"], None)
    check("location", after["location"], None)
    check("custom", after["custom"], None)
    check("availability", after["availability"], "busy")
    check("privacy", after["privacy"], "public")
    check("status", after["status"], "confirmed")
    check("conference", after["conference"], None)
    check("start", after["start"], before["start"])
    check("end", after["end"], before["end"])
except Exception as e:  # noqa: BLE001
    fails += 1
    print("ERROR", type(e).__name__, e, file=sys.stderr)
finally:
    if event_id:
        try:
            client.events.delete({"provider": provider, "calendar_id": calendar, "event_id": event_id})
        except Exception as e:  # noqa: BLE001
            fails += 1
            print("cleanup failed:", e, file=sys.stderr)
        try:
            gone = read(event_id)
        except Exception:  # noqa: BLE001
            gone = "unreadable"
        check("deleted", "gone" if gone is None else "still there", "gone")

print(f"\n{fails} FAIL" if fails else "\nall ok")
sys.exit(1 if fails else 0)
