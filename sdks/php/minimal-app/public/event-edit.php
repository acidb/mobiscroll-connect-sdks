<?php

declare(strict_types=1);

use Mobiscroll\Connect\Exceptions\MobiscrollConnectException;
use Mobiscroll\Connect\MobiscrollConnectClient;

header('Content-Type: text/html; charset=utf-8');

function escapeHtml(mixed $value): string
{
    return htmlspecialchars(is_scalar($value) ? (string)$value : '', ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

/**
 * One event by id, as the API's decoded array; null when it is missing or cannot be read.
 *
 * @param array<string, mixed> $options extra `events()->list()` parameters
 * @return array<string, mixed>|null
 */
function findEventById(MobiscrollConnectClient $client, string $provider, string $calendarId, string $eventId, array $options): ?array
{
    if ($provider === '' || $calendarId === '' || $eventId === '') {
        return null;
    }

    try {
        $result = $client->events()->list(['eventIds' => [$provider => [$calendarId => [$eventId]]]] + $options);
    } catch (MobiscrollConnectException) {
        return null;
    }

    foreach (is_array($result['events'] ?? null) ? $result['events'] : [] as $event) {
        if (is_array($event) && ($event['id'] ?? null) === $eventId) {
            return $event;
        }
    }

    return null;
}

/**
 * `singleEvents` false returns series masters and single events only, so an occurrence is read with
 * `singleEvents` true, inside a day around the `start` the events list passed (else the API's default window).
 *
 * @return array<string, mixed>|null
 */
function findOccurrence(MobiscrollConnectClient $client, string $provider, string $calendarId, string $eventId, string $start): ?array
{
    $window = [];
    if ($start !== '') {
        try {
            $around = new \DateTimeImmutable($start);
            $window = [
                'start' => $around->modify('-1 day')->setTimezone(new \DateTimeZone('UTC'))->format('Y-m-d\TH:i:s\Z'),
                'end' => $around->modify('+1 day')->setTimezone(new \DateTimeZone('UTC'))->format('Y-m-d\TH:i:s\Z'),
            ];
        } catch (\Exception) {
            $window = [];
        }
    }

    return findEventById($client, $provider, $calendarId, $eventId, ['singleEvents' => true] + $window);
}

/** A start/end value in UTC, the way the form sends it back (`Z`); empty when there is none. */
function editTime(mixed $value): string
{
    if (!is_string($value) || $value === '') {
        return '';
    }

    try {
        return (new \DateTimeImmutable($value))->setTimezone(new \DateTimeZone('UTC'))->format('Y-m-d\TH:i:s\Z');
    } catch (\Exception) {
        return '';
    }
}

/** A list of scalars as a comma-separated form value. */
function editList(mixed $value): string
{
    return implode(',', array_map('strval', array_filter(is_array($value) ? $value : [], 'is_scalar')));
}

/** The attendees, one email per line; the API sends objects with an `email`, plain strings are kept. */
function editAttendees(mixed $attendees): string
{
    $emails = [];
    foreach (is_array($attendees) ? $attendees : [] as $attendee) {
        $email = is_array($attendee) ? ($attendee['email'] ?? null) : $attendee;
        if (is_string($email) && $email !== '') {
            $emails[] = $email;
        }
    }

    return implode("\n", $emails);
}

/**
 * Values for the edit page: the ids from the query string and, when they name a readable event, its fields.
 *
 * `rec` is the rule to show: the event's own on a series master (`recIsOwn`, the box is ticked), else its
 * series' rule for an occurrence (unticked, so the rule is only sent when the user chooses to). No event or
 * a failed read leaves the old defaults.
 *
 * @return array<string, mixed>
 */
function editPageContext(?MobiscrollConnectClient $client): array
{
    // The first non-empty query parameter among the names (snake_case and camelCase are both accepted)
    $query = static function (string ...$keys): string {
        foreach ($keys as $key) {
            if (is_string($_GET[$key] ?? null) && $_GET[$key] !== '') {
                return $_GET[$key];
            }
        }

        return '';
    };

    $ctx = [
        'provider' => $query('provider') ?: 'google',
        'calendarId' => $query('calendar_id', 'calendarId'),
        'eventId' => $query('event_id', 'eventId'),
        'recurringEventId' => $query('recurring_event_id', 'recurringEventId'),
        'event' => null,
        'rec' => null,
        'recIsOwn' => false,
    ];
    $start = $query('start');

    if ($client === null || $query('provider') === '' || $ctx['calendarId'] === '' || $ctx['eventId'] === '' || empty($_SESSION['access_token'])) {
        return $ctx;
    }

    $client->auth()->setCredentials(new \Mobiscroll\Connect\TokenResponse(
        access_token: $_SESSION['access_token'],
        token_type: $_SESSION['token_type'] ?? 'Bearer',
        expires_in: $_SESSION['expires_in'] ?? null,
        refresh_token: $_SESSION['refresh_token'] ?? null,
    ));

    $event = findEventById($client, $ctx['provider'], $ctx['calendarId'], $ctx['eventId'], ['singleEvents' => false])
        ?? findOccurrence($client, $ctx['provider'], $ctx['calendarId'], $ctx['eventId'], $start);
    if ($event === null) {
        return $ctx;
    }

    $rec = is_array($event['recurrence'] ?? null) ? $event['recurrence'] : null;
    $recIsOwn = $rec !== null;
    if (!$recIsOwn) {
        if ($ctx['recurringEventId'] === '' && is_string($event['recurringEventId'] ?? null)) {
            $ctx['recurringEventId'] = $event['recurringEventId'];
        }
        $series = findEventById($client, $ctx['provider'], $ctx['calendarId'], $ctx['recurringEventId'], ['singleEvents' => false]);
        $rec = is_array($series['recurrence'] ?? null) ? $series['recurrence'] : null;
    }

    $ctx['event'] = [
        'title' => is_string($event['title'] ?? null) ? $event['title'] : '',
        'description' => is_string($event['description'] ?? null) ? $event['description'] : '',
        'location' => is_string($event['location'] ?? null) ? $event['location'] : '',
        'attendees' => editAttendees($event['attendees'] ?? null),
        'allDay' => ($event['allDay'] ?? false) === true,
        'start' => editTime($event['start'] ?? null),
        'end' => editTime($event['end'] ?? null),
    ];
    $ctx['rec'] = $rec;
    $ctx['recIsOwn'] = $recIsOwn;

    return $ctx;
}

$edit = editPageContext(isset($client) && $client instanceof MobiscrollConnectClient ? $client : null);
$editEvent = $edit['event'];
$rec = $edit['rec'];
?>
<!doctype html>
<html lang="en">

<head>
  <meta charset="utf-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1" />
  <title>Event Edit - Mobiscroll Connect SDK Tester</title>
  <style>
    :root {
      --bg: #0f172a;
      --panel: #111827;
      --text: #e5e7eb;
      --muted: #94a3b8;
      --border: #334155;
      --accent2: #06b6d4;
    }

    * { box-sizing: border-box; }

    body {
      margin: 0;
      font-family: ui-sans-serif, -apple-system, BlinkMacSystemFont, Segoe UI, sans-serif;
      color: var(--text);
      background:
        radial-gradient(1200px 500px at 10% -10%, #1e293b 0%, transparent 60%),
        radial-gradient(800px 400px at 95% 0%, #0c4a6e 0%, transparent 60%),
        var(--bg);
      min-height: 100vh;
      padding: 24px;
    }

    .wrap { width: min(1080px, 100%); margin: 0 auto; }

    .nav { display: flex; gap: 12px; margin-bottom: 12px; flex-wrap: wrap; }

    .nav a {
      color: var(--accent2);
      text-decoration: none;
      border: 1px solid var(--border);
      border-radius: 999px;
      padding: 6px 10px;
      font-size: 13px;
    }

    .panel {
      background: linear-gradient(180deg, #0b1220, var(--panel));
      border: 1px solid var(--border);
      border-radius: 12px;
      padding: 14px;
      box-shadow: 0 8px 24px rgba(0, 0, 0, 0.3);
      margin-bottom: 12px;
    }

    .row2 { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
    .field { margin-bottom: 8px; }
    .field label { display: block; margin-bottom: 4px; color: var(--muted); font-size: 12px; }
    .field input, .field textarea, .field select { width: 100%; border: 1px solid var(--border); border-radius: 8px; background: #0b1220; color: var(--text); padding: 8px 10px; font: inherit; }
    .field textarea { min-height: 64px; resize: vertical; }
    .field .help { color: var(--muted); font-size: 11px; margin-top: 4px; }
    #recurrenceContent[hidden] { display: none; }
    .checkbox { display: flex; align-items: center; gap: 8px; color: var(--muted); font-size: 12px; margin: 8px 0; }

    .btn {
      border: 1px solid var(--border);
      border-radius: 10px;
      padding: 10px 12px;
      color: var(--text);
      background: #111827;
      cursor: pointer;
      margin-right: 8px;
      margin-bottom: 8px;
    }

    pre {
      margin: 0;
      background: #020617;
      border: 1px solid #1e293b;
      border-radius: 10px;
      padding: 12px;
      overflow: auto;
      min-height: 260px;
      font-size: 12px;
      line-height: 1.4;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }

    .status { color: var(--muted); font-size: 13px; margin: 8px 0 12px; }
    .hint { color: var(--muted); font-size: 12px; margin-top: 6px; }
  </style>
</head>

<body>
  <div class="wrap">
    <div class="nav">
      <a href="/?action=ui">Home</a>
      <a href="/?action=calendars-page">Calendars</a>
      <a href="/?action=events-page">Events</a>
      <a href="/?action=event-edit-page">Event Edit</a>
    </div>

    <section class="panel">
      <h1>Create / Edit / Delete Event</h1>
      <div class="row2">
        <div class="field">
          <label for="editProvider">Provider</label>
          <input id="editProvider" type="text" value="<?= escapeHtml($edit['provider']) ?>" />
        </div>
        <div class="field">
          <label for="editCalendarId">Calendar ID</label>
          <input id="editCalendarId" type="text" value="<?= escapeHtml($edit['calendarId']) ?>" placeholder="calendar-id" />
        </div>
      </div>

      <div class="row2">
        <div class="field">
          <label for="editEventId">Event ID (for update/delete)</label>
          <input id="editEventId" type="text" value="<?= escapeHtml($edit['eventId']) ?>" placeholder="event-id" />
        </div>
        <div class="field">
          <label for="editRecurringEventId">Recurring Event ID (optional)</label>
          <input id="editRecurringEventId" type="text" value="<?= escapeHtml($edit['recurringEventId']) ?>" placeholder="recurring-event-id" />
        </div>
      </div>

      <div class="field">
        <label for="editTitle">Title</label>
        <input id="editTitle" type="text" value="<?= escapeHtml($editEvent['title'] ?? '') ?>" placeholder="Weekly Team Meeting" />
      </div>

      <div class="field">
        <label for="editDescription">Description</label>
        <input id="editDescription" type="text" value="<?= escapeHtml($editEvent['description'] ?? '') ?>" placeholder="Discuss project updates" />
      </div>

      <div class="field">
        <label for="editLocation">Location</label>
        <input id="editLocation" type="text" value="<?= escapeHtml($editEvent['location'] ?? '') ?>" placeholder="Conference Room A" />
      </div>

      <div class="field">
        <label for="editAttendees">Attendees</label>
        <textarea id="editAttendees" placeholder="email1@example.com&#10;email2@example.com"><?= escapeHtml($editEvent['attendees'] ?? '') ?></textarea>
        <div class="help">One email address per line</div>
      </div>

      <div class="row2">
        <div class="field">
          <label for="editStart">Start (ISO)</label>
          <input id="editStart" type="text" value="<?= escapeHtml($editEvent['start'] ?? '') ?>" />
        </div>
        <div class="field">
          <label for="editEnd">End (ISO)</label>
          <input id="editEnd" type="text" value="<?= escapeHtml($editEvent['end'] ?? '') ?>" />
        </div>
      </div>

      <div class="row2">
        <div class="field">
          <label for="editUpdateMode">Update Mode</label>
          <input id="editUpdateMode" type="text" placeholder="this | following | all" />
        </div>
        <div class="field">
          <label for="editDeleteMode">Delete Mode</label>
          <input id="editDeleteMode" type="text" placeholder="this | following | all" />
        </div>
      </div>

      <div class="checkbox">
        <input id="editAllDay" type="checkbox"<?= ($editEvent['allDay'] ?? false) ? ' checked' : '' ?> />
        <label for="editAllDay">All day event</label>
      </div>

      <div class="checkbox">
        <input id="editRecurrenceEnabled" type="checkbox"<?= $edit['recIsOwn'] ? ' checked' : '' ?> />
        <label for="editRecurrenceEnabled"><?= $edit['recIsOwn'] ? 'Recurrence' : ($rec !== null ? 'Recurrence (loaded from the series)' : 'Add recurrence') ?></label>
      </div>
      <?php if ($rec !== null && !$edit['recIsOwn']): ?>
      <div class="hint">The rule of this occurrence's series. Tick the box to send it, with the update mode "following" (this and following) or "all" (all events in series).</div>
      <?php endif; ?>
      <?php if (($rec['lossy'] ?? false) === true): ?>
      <div class="hint">This rule has parts Connect cannot describe; sending it back is refused. Change it before saving.</div>
      <?php endif; ?>
      <div id="recurrenceContent"<?= $edit['recIsOwn'] ? '' : ' hidden' ?>>
        <div class="row2">
          <div class="field">
            <label for="recFrequency">Frequency</label>
            <select id="recFrequency">
              <?php foreach (['DAILY' => 'Daily', 'WEEKLY' => 'Weekly', 'MONTHLY' => 'Monthly', 'YEARLY' => 'Yearly'] as $value => $label): ?>
              <option value="<?= $value ?>"<?= ($rec['frequency'] ?? null) === $value ? ' selected' : '' ?>><?= $label ?></option>
              <?php endforeach; ?>
            </select>
          </div>
          <div class="field">
            <label for="recInterval">Interval</label>
            <input id="recInterval" type="number" min="1" value="<?= escapeHtml($rec !== null ? ($rec['interval'] ?? '') : 1) ?>" />
            <div class="help">Repeat every N days/weeks/months</div>
          </div>
        </div>
        <div class="row2">
          <div class="field">
            <label for="recCount">Count</label>
            <input id="recCount" type="number" min="1" value="<?= escapeHtml($rec !== null ? ($rec['count'] ?? '') : 3) ?>" />
            <div class="help">Number of occurrences (ignored when Until is set)</div>
          </div>
          <div class="field">
            <label for="recUntil">Until</label>
            <input id="recUntil" type="text" value="<?= escapeHtml($rec['until'] ?? '') ?>" placeholder="20271231T235959Z" />
            <div class="help">Last possible start: YYYYMMDDTHHMMSSZ (UTC) or YYYYMMDD</div>
          </div>
        </div>
        <div class="field">
          <label for="recByDay">By Day</label>
          <input id="recByDay" type="text" value="<?= escapeHtml($rec !== null ? editList($rec['byDay'] ?? null) : 'MO,TU,WE,TH,FR,SA,SU') ?>" placeholder="MO,TU,WE,TH,FR" />
          <div class="help">Comma-separated: SU,MO,TU,WE,TH,FR,SA; monthly or yearly can take an ordinal, e.g. 2TU or -1FR</div>
        </div>
        <div class="row2">
          <div class="field">
            <label for="recByMonthDay">By Month Day</label>
            <input id="recByMonthDay" type="text" value="<?= escapeHtml(editList($rec['byMonthDay'] ?? null)) ?>" placeholder="15" />
            <div class="help">Comma-separated days of the month, e.g. 1,15 or -1 for the last</div>
          </div>
          <div class="field">
            <label for="recByMonth">By Month</label>
            <input id="recByMonth" type="text" value="<?= escapeHtml(editList($rec['byMonth'] ?? null)) ?>" placeholder="3" />
            <div class="help">Comma-separated months, 1-12</div>
          </div>
        </div>
        <div class="row2">
          <div class="field">
            <label for="recBySetPos">By Set Position</label>
            <input id="recBySetPos" type="text" value="<?= escapeHtml(editList($rec['bySetPos'] ?? null)) ?>" placeholder="-1" />
            <div class="help">Comma-separated positions within each period, e.g. -1 for the last</div>
          </div>
          <div class="field">
            <label for="recWeekStart">Week Start</label>
            <select id="recWeekStart">
              <option value="">Default (Monday)</option>
              <?php foreach (['MO' => 'Monday', 'TU' => 'Tuesday', 'WE' => 'Wednesday', 'TH' => 'Thursday', 'FR' => 'Friday', 'SA' => 'Saturday', 'SU' => 'Sunday'] as $value => $label): ?>
              <option value="<?= $value ?>"<?= ($rec['weekStart'] ?? null) === $value ? ' selected' : '' ?>><?= $label ?></option>
              <?php endforeach; ?>
            </select>
          </div>
        </div>
      </div>

      <button class="btn" id="btnAuthUrl">Generate Auth URL</button>
      <button class="btn" id="btnSession">Check Session</button>
      <button class="btn" id="btnCreateEvent">Create Event</button>
      <button class="btn" id="btnUpdateEvent">Update Event</button>
      <button class="btn" id="btnDeleteEvent">Delete Event</button>
      <div class="hint">For update and delete, provide Event ID. For recurring instances, also provide Recurring Event ID and mode.</div>
      <div class="status" id="status">Ready</div>
    </section>

    <section class="panel">
      <pre id="output">{\n  "hint": "Use create/update/delete buttons"\n}</pre>
    </section>
  </div>

  <script>
    const statusEl = document.getElementById('status');
    const output = document.getElementById('output');

    function setStatus(text) { statusEl.textContent = text; }

    function setDefaultDates() {
      const now = new Date();
      const later = new Date(now.getTime() + 60 * 60 * 1000);
      const startEl = document.getElementById('editStart');
      const endEl = document.getElementById('editEnd');
      if (!startEl.value) startEl.value = now.toISOString();
      if (!endEl.value) endEl.value = later.toISOString();
    }

    function intList(id) {
      const raw = document.getElementById(id).value.trim();
      if (!raw) return [];
      return raw.split(',').map(function (p) { return parseInt(p.trim(), 10); }).filter(function (n) { return !isNaN(n); });
    }

    function getRecurrence() {
      const rec = { frequency: document.getElementById('recFrequency').value };
      const interval = parseInt(document.getElementById('recInterval').value, 10);
      if (!isNaN(interval)) rec.interval = interval;
      // count and until cannot both be set; until wins when given. Neither: the series has no end.
      const until = document.getElementById('recUntil').value.trim();
      const count = parseInt(document.getElementById('recCount').value, 10);
      if (until) {
        rec.until = until;
      } else if (!isNaN(count)) {
        rec.count = count;
      }
      const byDay = document.getElementById('recByDay').value.split(',').map(function (d) { return d.trim(); }).filter(Boolean);
      if (byDay.length) rec.byDay = byDay;
      const byMonthDay = intList('recByMonthDay');
      if (byMonthDay.length) rec.byMonthDay = byMonthDay;
      const byMonth = intList('recByMonth');
      if (byMonth.length) rec.byMonth = byMonth;
      const bySetPos = intList('recBySetPos');
      if (bySetPos.length) rec.bySetPos = bySetPos;
      const weekStart = document.getElementById('recWeekStart').value;
      if (weekStart) rec.weekStart = weekStart;
      return rec;
    }

    function getPayload(type) {
      const payload = {};
      const provider = document.getElementById('editProvider').value.trim();
      const calendarId = document.getElementById('editCalendarId').value.trim();
      const eventId = document.getElementById('editEventId').value.trim();
      const recurringEventId = document.getElementById('editRecurringEventId').value.trim();
      const title = document.getElementById('editTitle').value.trim();
      const description = document.getElementById('editDescription').value.trim();
      const location = document.getElementById('editLocation').value.trim();
      const start = document.getElementById('editStart').value.trim();
      const end = document.getElementById('editEnd').value.trim();
      const allDay = document.getElementById('editAllDay').checked;
      const updateMode = document.getElementById('editUpdateMode').value.trim();
      const deleteMode = document.getElementById('editDeleteMode').value.trim();

      if (provider) payload.provider = provider;
      if (calendarId) payload.calendarId = calendarId;
      if (eventId) payload.eventId = eventId;
      if (recurringEventId) payload.recurringEventId = recurringEventId;

      if (type !== 'delete-event') {
        if (title) payload.title = title;
        if (description) payload.description = description;
        if (location) payload.location = location;
        if (start) payload.start = start;
        if (end) payload.end = end;
        payload.allDay = allDay;
        const attendees = document.getElementById('editAttendees').value.split('\n').map(function (a) { return a.trim(); }).filter(Boolean);
        if (attendees.length) payload.attendees = attendees;
        if (document.getElementById('editRecurrenceEnabled').checked) payload.recurrence = getRecurrence();
      }

      if (type === 'update-event' && updateMode) payload.updateMode = updateMode;
      if (type === 'delete-event' && deleteMode) payload.deleteMode = deleteMode;
      return payload;
    }

    async function runSimpleAction(action) {
      setStatus('Running ' + action + '...');
      try {
        const res = await fetch('/?action=' + encodeURIComponent(action), { credentials: 'same-origin' });
        const data = await res.json();
        output.textContent = JSON.stringify(data, null, 2);
        setStatus(res.ok ? 'Done: ' + action : 'Action failed: ' + action);
      } catch (err) {
        output.textContent = JSON.stringify({ ok: false, error: err instanceof Error ? err.message : String(err) }, null, 2);
        setStatus('Request failed');
      }
    }

    async function runJsonAction(action, payload) {
      setStatus('Running ' + action + '...');
      try {
        const res = await fetch('/?action=' + encodeURIComponent(action), {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(payload || {})
        });
        const data = await res.json();
        output.textContent = JSON.stringify(data, null, 2);
        if (res.ok && action === 'update-event' && payload && payload.updateMode === 'following' && data && data.id) {
          // Updating "this and following" splits the series: the API returns the new series, with a new id
          document.getElementById('editEventId').value = data.id;
          document.getElementById('editRecurringEventId').value = '';
          setStatus('Done: ' + action + '. The series was split; the form now points at the new series (' + data.id + ').');
        } else {
          setStatus(res.ok ? 'Done: ' + action : 'Action failed: ' + action);
        }
      } catch (err) {
        output.textContent = JSON.stringify({ ok: false, error: err instanceof Error ? err.message : String(err) }, null, 2);
        setStatus('Request failed');
      }
    }

    document.getElementById('btnAuthUrl').addEventListener('click', () => runSimpleAction('auth-url'));
    document.getElementById('btnSession').addEventListener('click', () => runSimpleAction('session'));
    document.getElementById('btnCreateEvent').addEventListener('click', () => runJsonAction('create-event', getPayload('create-event')));
    document.getElementById('btnUpdateEvent').addEventListener('click', () => runJsonAction('update-event', getPayload('update-event')));
    document.getElementById('btnDeleteEvent').addEventListener('click', () => runJsonAction('delete-event', getPayload('delete-event')));

    document.getElementById('editRecurrenceEnabled').addEventListener('change', (e) => {
      document.getElementById('recurrenceContent').hidden = !e.target.checked;
    });

    setDefaultDates();
  </script>
</body>

</html>
