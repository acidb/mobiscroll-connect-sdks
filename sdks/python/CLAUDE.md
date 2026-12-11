# CLAUDE.md — Mobiscroll Connect Python SDK

## AI Assistant Guidelines

Communication:

- Be extremely concise. Skip introductory and concluding fluff. Get straight to the answer.
- If a question is about code, provide the code block first, then explain briefly afterward.
- Never hallucinate. If you don't know something or a library version is too new, say so immediately.
- Focus on architectural patterns, edge cases, and optimization. Do not explain basic programming concepts.

Coding Standards:

- Default to Python 3.9+ compatible code with type annotations throughout.
- Favor modular, reusable code. Include proper error handling and edge cases; do not just provide the "happy path."
- Keep logic decoupled from transport concerns where possible.

Formatting:

- When modifying existing code, provide the entire function or class for easy copy-pasting. Never truncate code with comments like `# ... rest of code` unless the file is excessively long.
- Type annotations are required on all public methods and module-level functions.

## Project Overview

Python 3.9+ client library for the Mobiscroll Connect API. Enables calendar and event management across Google Calendar, Microsoft Outlook, Apple Calendar, and CalDAV through a single SDK.

- **PyPI**: `mobiscroll-connect-sdk`
- **Package**: `mobiscroll_connect`
- **HTTP client**: httpx (sync + async, same API surface)
- **Test framework**: pytest + pytest-asyncio + respx
- **Static analysis**: mypy (strict), ruff

---

## Architecture

```
MobiscrollConnectClient        — public sync entry point; constructs and wires all internals
  └── ApiClient                — sync HTTP layer (httpx); auth headers; token refresh; error mapping
        ├── resources/Auth     — generate_auth_url, get_token, set_credentials, get_connection_status, disconnect, revoke
        ├── resources/Calendars — list()
        ├── resources/Events   — list(), iter_all(), create(), update(), delete()
        └── resources/Webhooks — subscribe_webhook(), unsubscribe_webhook(), verify_webhook()

mobiscroll_connect.aio:
AsyncMobiscrollConnectClient   — async counterpart; identical public API, all methods are coroutines
  └── AsyncApiClient           — async HTTP layer (httpx.AsyncClient); asyncio.Lock for refresh dedup
        ├── aio/resources/AsyncAuth, AsyncCalendars, AsyncEvents, AsyncWebhooks

Config                         — frozen dataclass: client_id, client_secret, redirect_uri, base_url, timeout, webhook_public_key
TokenResponse                  — frozen dataclass: access_token, token_type, expires_in, refresh_token
CalendarEvent                  — frozen dataclass for API event responses; `recurrence` is an EventRecurrence on series masters
EventRecurrence                — frozen dataclass: a series master's rule + exceptions (strings) + lossy; `to_dict()` gives the wire format, so a returned one can be sent back
RecurrenceRule                 — TypedDict (wire keys) documenting the `recurrence` input of events.create()/update()
EventsListResponse             — frozen dataclass wrapping list[CalendarEvent] + pagination; iterable
Calendar                       — frozen dataclass for calendar list entries
ConnectionStatusResponse       — frozen dataclass for /oauth/connection-status
DisconnectResponse             — frozen dataclass for /oauth/disconnect
RevokeResponse                 — frozen dataclass for /oauth/revoke
WebhookDelivery                — frozen dataclass for a verified delivery; events are WebhookEvent (CalendarEvent + change_type; conference is the raw dict as delivered, not the GET /events string, and is annotated `Mapping[str, Any] | None`)

Exceptions:
  MobiscrollConnectError       — base; .message and .code
  AuthenticationError          — 401/403
  ValidationError              — 400/422; .details, .reason (the API's `code`, e.g. recurrence_invalid; .code stays VALIDATION_ERROR)
  NotFoundError                — 404
  RateLimitError               — 429; .retry_after
  ServerError                  — 5xx; .status_code
  NetworkError                 — transport failures
  WebhookVerificationError     — webhook delivery failed verification; .reason

_internal/errors.py            — map_response_error, map_transport_error (pure functions, shared by sync+async)
_internal/payloads.py          — build_list_events_query, build_event_payload, build_recurrence_payload, build_delete_query (pure, shared)
_internal/webhook_keys.py      — WebhookKeyStore: process-wide webhook key cache (shared by sync+async)
webhook_verification.py        — verify_webhook_signature (pure Ed25519 v1a check), parse_webhook_delivery
```

### Token refresh

`ApiClient` catches a 401 on every `get/post/put/delete` call. If a refresh token is stored, it acquires a `threading.Lock` (sync) or `asyncio.Lock` (async), POSTs to `oauth/token` with Basic auth (`base64(client_id:client_secret)`), merges the new tokens (preserving the old refresh token if the server does not issue a new one), invokes the `on_tokens_refreshed` callback, then retries the original request once. `post_form` is excluded from retry — it is the token exchange path itself.

### Path normalisation

All request paths are `lstrip`-ed to strip leading slashes. httpx `base_url` is `https://connect.mobiscroll.com/api` with paths resolved relatively.

### Route fallbacks in Auth

`get_connection_status` and `disconnect` attempt `/oauth/*` first, catch `MobiscrollConnectError`, then fall back to the legacy path without the `/oauth` prefix. This matches PHP SDK behavior and handles older server deployments.

---

## Essential Commands

```bash
# Install in editable mode with dev dependencies
pip install -e ".[dev]"

# Run tests
pytest

# Single test file
pytest tests/test_auth.py -v

# Type checking
mypy mobiscroll_connect

# Linting
ruff check mobiscroll_connect tests

# Run the minimal Flask test app
cd minimal-app
pip install -r requirements.txt
python app.py
# Open http://localhost:8000/?action=ui
```

---

## File Map

| File                                       | Purpose                                                            |
| ------------------------------------------ | ------------------------------------------------------------------ |
| `mobiscroll_connect/client.py`             | Public sync API surface; constructs ApiClient + resources          |
| `mobiscroll_connect/api_client.py`         | Sync HTTP methods, token refresh, error mapping                    |
| `mobiscroll_connect/async_api_client.py`   | Async HTTP layer; identical surface, asyncio.Lock                  |
| `mobiscroll_connect/aio/client.py`         | AsyncMobiscrollConnectClient                                       |
| `mobiscroll_connect/aio/resources.py`      | AsyncAuth, AsyncCalendars, AsyncEvents, AsyncWebhooks              |
| `mobiscroll_connect/config.py`             | Immutable client config dataclass                                  |
| `mobiscroll_connect/models.py`             | All response DTOs (frozen dataclasses with `from_dict` classmethods)|
| `mobiscroll_connect/exceptions.py`         | Exception hierarchy                                                |
| `mobiscroll_connect/resources/auth.py`     | OAuth flow methods                                                 |
| `mobiscroll_connect/resources/calendars.py`| Calendar listing                                                   |
| `mobiscroll_connect/resources/events.py`   | Event CRUD + iter_all pagination helper                            |
| `mobiscroll_connect/resources/webhooks.py` | Webhook subscribe/unsubscribe/verify                               |
| `mobiscroll_connect/webhook_verification.py` | `verify_webhook_signature` (pure Ed25519 `v1a` check)            |
| `mobiscroll_connect/_internal/errors.py`   | HTTP status → exception mapping (shared)                           |
| `mobiscroll_connect/_internal/payloads.py` | Query/payload builders (shared, pure functions)                    |
| `mobiscroll_connect/_internal/webhook_keys.py` | Process-wide webhook key cache (shared by sync+async)          |
| `tests/`                                   | pytest tests (auth, calendars, events, models, payloads, async)    |
| `minimal-app/app.py`                       | Reference Flask implementation (action-dispatch pattern)           |
| `minimal-app/templates/`                   | Dark-theme UI pages (ui, calendars, events, event_edit)            |

---

## Coding Standards

- All models are `@dataclass(frozen=True)` — no Pydantic. Runtime dependencies are `httpx` and `cryptography` (Ed25519 webhook signatures) only.
- Wire format is camelCase; all Python-facing properties are snake_case. `from_dict` classmethods handle the mapping.
- Resources are attributes on the client (`client.events.list()`), not callable getters.
- Use `from __future__ import annotations` on every file for forward-reference compatibility with Python 3.9.
- No inline comments except where logic is genuinely non-obvious.

---

## Testing Patterns

- HTTP is mocked with `respx` — each test function is decorated with `@respx.mock` (do not use it as a class decorator; it silently skips test methods in pytest).
- Async tests use `pytest-asyncio` with `asyncio_mode = "auto"` in `pyproject.toml` — no `@pytest.mark.asyncio` needed.
- `tests/conftest.py` provides a `make_client()` fixture with dummy credentials.
- Do not mock model parsing with hardcoded strings; prefer calling `from_dict` directly in unit tests.

---

## Key Invariants

- `post_form` never retries on 401 — it is the token exchange path itself.
- `auth.revoke` posts with `refresh_on_401=False` so it can never mint new tokens, has no legacy-route fallback, and calls `clear_credentials()` only when it revoked the stored token (no argument).
- Token merge on refresh: `refresh_token = new_tokens.refresh_token or current.refresh_token`.
- `build_list_events_query` caps `page_size` at 1000 and serialises `single_events` as `"true"`/`"false"` strings (not booleans) — it goes into a URL query string.
- `build_event_payload` passes keys through unchanged, so `"recurrence": None` stays in the update body and is sent as JSON `null`, as in 1.7.x (the API keeps the rule, as for an absent key); an absent key is not sent. An `EventRecurrence` value is serialized with `to_dict()`; a `recurrence` dict goes through `build_recurrence_payload`, which maps `by_day`, `by_month_day`, `by_month`, `by_set_pos` and `week_start` to the wire names (the wire name wins when both are given) and passes other keys through.
- `CalendarEvent.from_dict` raises `ValueError` for missing required fields (`provider`, `id`, `calendarId`).
- All HTTP verbs set `Authorization: Bearer {token}` headers — never embed tokens in query strings or bodies.
- `on_tokens_refreshed` callback exceptions are swallowed — persistence failures must not break the refresh path.
- The async `on_tokens_refreshed` callback can be sync or async; `AsyncApiClient` detects coroutines via `asyncio.iscoroutine` and awaits them.
- Webhook verification: the key cache is **per keys URL, process-wide**, shared by sync and async clients (customers often create a client per request), fetched lazily, refreshed per `Cache-Control`, re-fetched at most once a minute after a failed match, and keeps the last good keys when a fetch fails. A fetch in flight is a `concurrent.futures.Future` that threads and coroutines all wait on. The pinned `webhook_public_key` is used **only when no fetched keys exist** — merging it in would keep a retired (possibly compromised) key valid. The key fetch is a plain `httpx.get`, never the authenticated client. Test vectors in `tests/fixtures/webhook-vectors.json` come from the Connect server's signer and are shared by all seven SDKs.
- `build_event_payload` keeps a key set to `None`, so `events.update` sends it as JSON `null`: it removes `title`, `description`, `location`, `attendees`, `custom` and `conference` (resets `availability`, `privacy`, `status`); `start`, `end`, `all_day` as `None` count as omitted (IMP-13, 1.8.0). `test_update_with_none_fields_*` pins it.
