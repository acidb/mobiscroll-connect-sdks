<?php
declare(strict_types=1);

/**
 * IMP-13 (1.8.0) live check for the PHP SDK: `events()->update()` with `null` removes the value of a field.
 *
 * Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
 *   1. events()->create() with title, description, location, custom, availability, privacy, status and conference set
 *   2. events()->update() with only a new title        -> every other field keeps its value
 *   3. events()->update() with null on the nine fields  -> the values are removed / reset (the same call worked in 1.7.x)
 *   4. events()->delete(), then a read that must not find the event
 * Each step is read back with events()->list(). The event is deleted even when a check fails.
 *
 * Usage (PHP 8.1+, `composer install` in sdks/php):
 *   CONNECT_TOKEN=<token> php scripts/imp13/php.php --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
 * The token is read from the environment, never printed or written. Hosts other than localhost are refused.
 * Not checked here: the provider's own app, attendees (none on the event).
 */

require __DIR__ . '/../../sdks/php/vendor/autoload.php';

use GuzzleHttp\Client as GuzzleClient;
use Mobiscroll\Connect\MobiscrollConnectClient;
use Mobiscroll\Connect\TokenResponse;

$opts = [];
foreach (array_slice($argv, 1) as $a) {
    if (preg_match('/^--([a-z]+)=(.*)$/s', $a, $m)) {
        $opts[$m[1]] = $m[2];
    }
}
function fail(string $m): never
{
    fwrite(STDERR, $m . "\n");
    exit(2);
}

$token = getenv('CONNECT_TOKEN');
$calendar = $opts['calendar'] ?? null;
$base = rtrim($opts['base'] ?? 'http://localhost:3000/api', '/');
$provider = $opts['provider'] ?? 'caldav';
if ($token === false || $token === '') {
    fail('Set CONNECT_TOKEN in the environment.');
}
if ($calendar === null) {
    fail('--calendar=<calendarId> is required.');
}
if (!preg_match('~^https?://(localhost|127\.0\.0\.1)(:\d+)?(/|$)~', $base)) {
    fail("Refusing $base: only localhost.");
}

$client = new MobiscrollConnectClient('imp13', 'imp13', 'http://localhost/cb');
// The SDK has no base URL option: replace the HTTP client of its ApiClient with one that points at localhost.
$apiProp = new ReflectionProperty($client, 'apiClient');
$api = $apiProp->getValue($client);
$httpProp = new ReflectionProperty($api, 'httpClient');
$httpProp->setValue($api, new GuzzleClient([
    'base_uri' => $base . '/',
    'timeout' => 30.0,
    'headers' => ['Content-Type' => 'application/json'],
]));
$client->auth()->setCredentials(new TokenResponse($token, 'Bearer', 3600));

$title = 'zz-sdk-php ' . base_convert((string)(int)(microtime(true) * 1000), 10, 36);
$window = ['start' => '2027-02-20T00:00:00Z', 'end' => '2027-05-01T00:00:00Z'];

function blank(mixed $v): mixed
{
    return $v === null || $v === '' || $v === [] ? null : $v;
}
function iso(mixed $v): ?string
{
    return $v ? (new DateTime((string)$v))->setTimezone(new DateTimeZone('UTC'))->format('c') : null;
}
/** @param array<string, mixed>|null $e */
function snap(?array $e): ?array
{
    if ($e === null) {
        return null;
    }
    $custom = blank($e['custom'] ?? null);
    if (is_array($custom)) {
        ksort($custom);
    }
    return [
        'title' => blank($e['title'] ?? null), 'description' => blank($e['description'] ?? null),
        'location' => blank($e['location'] ?? null),
        'start' => iso($e['start'] ?? null), 'end' => iso($e['end'] ?? null),
        'custom' => $custom === null ? null : json_encode($custom),
        'availability' => $e['availability'] ?? null, 'privacy' => $e['privacy'] ?? null, 'status' => $e['status'] ?? null,
        'conference' => blank($e['conference'] ?? null) ?? blank($e['conferenceData']['url'] ?? null),
    ];
}
function readEvent(MobiscrollConnectClient $client, string $provider, string $calendar, array $window, string $id): ?array
{
    $r = $client->events()->list($window + [
        'calendarIds' => [$provider => [$calendar]], 'singleEvents' => false, 'pageSize' => 100,
    ]);
    foreach ($r['events'] ?? [] as $e) {
        if (($e['id'] ?? null) === $id) {
            return snap($e);
        }
    }
    return null;
}

$fails = 0;
function check(string $name, mixed $got, mixed $want): void
{
    global $fails;
    $ok = $got === $want;
    if (!$ok) {
        $fails++;
    }
    printf("  %s %-14s %s%s\n", $ok ? 'ok  ' : 'FAIL', $name, $got ?? '-', $ok ? '' : '   (expected ' . ($want ?? '-') . ')');
}

$id = null;
try {
    $created = $client->events()->create([
        'provider' => $provider, 'calendarId' => $calendar, 'title' => $title, 'description' => 'zz description',
        'location' => 'zz location', 'start' => '2027-03-01T10:00:00Z', 'end' => '2027-03-01T11:00:00Z',
        'custom' => ['k1' => 'one', 'k2' => 'two'], 'availability' => 'free', 'privacy' => 'private',
        'status' => 'tentative', 'conference' => 'https://example.com/zz-conn-meeting',
    ]);
    $id = $created->id;
    $before = readEvent($client, $provider, $calendar, $window, $id);
    echo "created $id\n";

    echo "\nupdate with only a new title: every other field keeps its value\n";
    $client->events()->update(['provider' => $provider, 'calendarId' => $calendar, 'eventId' => $id, 'title' => $title . ' renamed']);
    $kept = readEvent($client, $provider, $calendar, $window, $id);
    check('title', $kept['title'], $title . ' renamed');
    foreach ($before as $f => $v) {
        if ($f !== 'title') {
            check($f, $kept[$f], $v);
        }
    }

    echo "\nupdate with null on title, description, location, attendees, custom, availability, privacy, status, conference\n";
    $client->events()->update([
        'provider' => $provider, 'calendarId' => $calendar, 'eventId' => $id,
        'title' => null, 'description' => null, 'location' => null, 'attendees' => null, 'custom' => null,
        'availability' => null, 'privacy' => null, 'status' => null, 'conference' => null,
    ]);
    $after = readEvent($client, $provider, $calendar, $window, $id);
    check('title', $after['title'], null);
    check('description', $after['description'], null);
    check('location', $after['location'], null);
    check('custom', $after['custom'], null);
    check('availability', $after['availability'], 'busy');
    check('privacy', $after['privacy'], 'public');
    check('status', $after['status'], 'confirmed');
    check('conference', $after['conference'], null);
    check('start', $after['start'], $before['start']);
    check('end', $after['end'], $before['end']);
} catch (Throwable $e) {
    $fails++;
    fwrite(STDERR, 'ERROR ' . get_class($e) . ' ' . $e->getMessage() . "\n");
} finally {
    if ($id !== null) {
        try {
            $client->events()->delete(['provider' => $provider, 'calendarId' => $calendar, 'eventId' => $id]);
        } catch (Throwable $e) {
            $fails++;
            fwrite(STDERR, 'cleanup failed: ' . $e->getMessage() . "\n");
        }
        try {
            $gone = readEvent($client, $provider, $calendar, $window, $id);
        } catch (Throwable) {
            $gone = ['unreadable' => true];
        }
        check('deleted', $gone === null ? 'gone' : 'still there', 'gone');
    }
}

echo $fails > 0 ? "\n$fails FAIL\n" : "\nall ok\n";
exit($fails > 0 ? 1 : 0);
