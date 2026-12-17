<?php

declare(strict_types=1);

namespace Mobiscroll\Connect\Tests\Unit;

use GuzzleHttp\Client as GuzzleClient;
use GuzzleHttp\Handler\MockHandler;
use GuzzleHttp\HandlerStack;
use GuzzleHttp\Psr7\Response;
use Mobiscroll\Connect\{CalendarEvent, EventRecurrence, TokenResponse};
use Mobiscroll\Connect\Exceptions\ValidationError;

class EventWritesTest extends BaseTestCase
{
    private const EVENT = [
        'provider' => 'google',
        'id' => 'evt-1',
        'calendarId' => 'primary',
        'title' => 'Team sync',
        'start' => '2026-03-20T09:00:00.000Z',
        'end' => '2026-03-20T09:30:00.000Z',
        'allDay' => false,
        'conference' => 'https://meet.google.com/abc-defg-hij',
        'conferenceData' => ['provider' => 'hangoutsMeet', 'conferenceId' => 'abc-defg-hij'],
    ];

    private const MASTER_RECURRENCE = [
        'frequency' => 'MONTHLY',
        'interval' => 1,
        'byDay' => ['TU'],
        'bySetPos' => [-1],
        'weekStart' => 'MO',
        'exceptions' => ['20270427T080000Z'],
        'lossy' => false,
    ];

    /**
     * @param array<int, Response> $responses queued in consumption order
     */
    private function mockHttpClient(array $responses): MockHandler
    {
        $mockHandler = new MockHandler($responses);
        $httpClient = new GuzzleClient(['handler' => HandlerStack::create($mockHandler)]);

        $apiClient = (new \ReflectionObject($this->client))->getProperty('apiClient')->getValue($this->client);
        if ($apiClient === null) {
            throw new \RuntimeException('apiClient property is null');
        }
        (new \ReflectionObject($apiClient))->getProperty('httpClient')->setValue($apiClient, $httpClient);
        $apiClient->setCredentials(new TokenResponse(access_token: 'test-token', expires_in: 3600));

        return $mockHandler;
    }

    public function testCreateReturnsTheBareEvent(): void
    {
        $this->mockHttpClient([new Response(201, [], (string)json_encode(self::EVENT))]);

        $event = $this->client->events()->create([
            'provider' => 'google',
            'calendarId' => 'primary',
            'title' => 'Team sync',
            'start' => '2026-03-20T09:00:00Z',
            'end' => '2026-03-20T09:30:00Z',
        ]);

        $this->assertInstanceOf(CalendarEvent::class, $event);
        $this->assertSame('evt-1', $event->id);
        $this->assertSame('https://meet.google.com/abc-defg-hij', $event->conference);
    }

    public function testCreateSendsConferenceFields(): void
    {
        $mockHandler = $this->mockHttpClient([new Response(201, [], (string)json_encode(self::EVENT))]);

        $this->client->events()->create([
            'provider' => 'google',
            'calendarId' => 'primary',
            'title' => 'Team sync',
            'start' => '2026-03-20T09:00:00Z',
            'end' => '2026-03-20T09:30:00Z',
            'attendees' => ['ana@company.com'],
            'conferenceData' => ['autoGenerate' => true],
        ]);

        $request = $mockHandler->getLastRequest();
        $this->assertNotNull($request);
        /** @var array<string, mixed> $sent */
        $sent = json_decode((string)$request->getBody(), true);
        $this->assertSame(['ana@company.com'], $sent['attendees']);
        $this->assertSame(['autoGenerate' => true], $sent['conferenceData']);
    }

    public function testUpdateReturnsTheBareEvent(): void
    {
        $this->mockHttpClient([new Response(200, [], (string)json_encode(['title' => 'Renamed'] + self::EVENT))]);

        $event = $this->client->events()->update([
            'provider' => 'google',
            'calendarId' => 'primary',
            'eventId' => 'evt-1',
            'title' => 'Renamed',
        ]);

        $this->assertSame('Renamed', $event->title);
    }

    public function testCreateAcceptsAnEventEnvelope(): void
    {
        $this->mockHttpClient([new Response(201, [], (string)json_encode(['event' => self::EVENT]))]);

        $event = $this->client->events()->create([
            'provider' => 'google',
            'calendarId' => 'primary',
            'title' => 'Team sync',
            'start' => '2026-03-20T09:00:00Z',
            'end' => '2026-03-20T09:30:00Z',
        ]);

        $this->assertSame('evt-1', $event->id);
    }

    public function testDeleteAcceptsANoContentResponse(): void
    {
        $mockHandler = $this->mockHttpClient([new Response(204)]);

        $result = $this->client->events()->delete(['provider' => 'google', 'calendarId' => 'primary', 'eventId' => 'evt-1']);

        $this->assertSame([], $result);
        $request = $mockHandler->getLastRequest();
        $this->assertNotNull($request);
        $this->assertSame('DELETE', $request->getMethod());
    }

    public function testDeleteFailureThrowsValidationError(): void
    {
        $this->mockHttpClient([new Response(400, [], (string)json_encode(['message' => 'Event not found']))]);

        $this->expectException(ValidationError::class);
        $this->expectExceptionMessage('Event not found');

        $this->client->events()->delete(['provider' => 'google', 'calendarId' => 'primary', 'eventId' => 'evt-1']);
    }

    /**
     * @return array<string, mixed>
     */
    private function lastRequestBody(MockHandler $mockHandler): array
    {
        $request = $mockHandler->getLastRequest();
        $this->assertNotNull($request);
        /** @var array<string, mixed> $sent */
        $sent = json_decode((string)$request->getBody(), true);

        return $sent;
    }

    public function testCreateSendsWeekStartBySetPosAndOrdinalByDay(): void
    {
        $mockHandler = $this->mockHttpClient([
            new Response(201, [], (string)json_encode(self::EVENT)),
            new Response(201, [], (string)json_encode(self::EVENT)),
        ]);
        $base = [
            'provider' => 'google',
            'calendarId' => 'primary',
            'title' => 'Review',
            'start' => '2027-03-09T10:00:00Z',
            'end' => '2027-03-09T11:00:00Z',
        ];

        $this->client->events()->create($base + [
            'recurrence' => ['frequency' => 'MONTHLY', 'byDay' => ['2TU'], 'weekStart' => 'SU', 'count' => 6],
        ]);
        $this->assertSame(
            ['frequency' => 'MONTHLY', 'byDay' => ['2TU'], 'weekStart' => 'SU', 'count' => 6],
            $this->lastRequestBody($mockHandler)['recurrence'],
        );

        $this->client->events()->create($base + [
            'recurrence' => ['frequency' => 'MONTHLY', 'byDay' => ['MO', 'TU', 'WE', 'TH', 'FR'], 'bySetPos' => [-1]],
        ]);
        $this->assertSame(
            ['frequency' => 'MONTHLY', 'byDay' => ['MO', 'TU', 'WE', 'TH', 'FR'], 'bySetPos' => [-1]],
            $this->lastRequestBody($mockHandler)['recurrence'],
        );
    }

    public function testCreateReturnsTheRecurrenceOfTheMaster(): void
    {
        $this->mockHttpClient([new Response(201, [], (string)json_encode(['recurrence' => self::MASTER_RECURRENCE] + self::EVENT))]);

        $event = $this->client->events()->create([
            'provider' => 'google',
            'calendarId' => 'primary',
            'title' => 'Team sync',
            'start' => '2026-03-20T09:00:00Z',
            'end' => '2026-03-20T09:30:00Z',
            'recurrence' => ['frequency' => 'MONTHLY', 'byDay' => ['TU'], 'bySetPos' => [-1]],
        ]);

        $this->assertInstanceOf(EventRecurrence::class, $event->recurrence);
        $this->assertSame(['20270427T080000Z'], $event->recurrence->exceptions);
    }

    public function testUpdateWithNullRecurrenceSendsJsonNull(): void
    {
        $mockHandler = $this->mockHttpClient([new Response(200, [], (string)json_encode(self::EVENT))]);

        $event = $this->client->events()->update([
            'provider' => 'google',
            'calendarId' => 'primary',
            'eventId' => 'evt-1',
            'recurrence' => null,
        ]);

        $request = $mockHandler->getLastRequest();
        $this->assertNotNull($request);
        $raw = (string)$request->getBody();
        $this->assertStringContainsString('"recurrence":null', str_replace(' ', '', $raw));
        $this->assertSame(
            ['provider' => 'google', 'calendarId' => 'primary', 'eventId' => 'evt-1', 'recurrence' => null],
            json_decode($raw, true),
        );
        $this->assertNull($event->recurrence);
    }

    public function testUpdateWithNullFieldsSendsJsonNullAndKeepsOmittedKeysOut(): void
    {
        $mockHandler = $this->mockHttpClient([new Response(200, [], (string)json_encode(self::EVENT))]);

        $this->client->events()->update([
            'provider' => 'caldav',
            'calendarId' => 'c',
            'eventId' => 'e',
            'title' => null,
            'description' => null,
            'location' => null,
            'attendees' => null,
            'custom' => null,
            'availability' => null,
            'privacy' => null,
            'status' => null,
            'conference' => null,
        ]);

        $body = $this->lastRequestBody($mockHandler);
        foreach (['title', 'description', 'location', 'attendees', 'custom', 'availability', 'privacy', 'status', 'conference'] as $key) {
            $this->assertArrayHasKey($key, $body, $key);
            $this->assertNull($body[$key], $key);
        }
        $this->assertArrayNotHasKey('start', $body);
        $this->assertArrayNotHasKey('recurrence', $body);
    }

    public function testUpdateWithoutRecurrenceDoesNotSendIt(): void
    {
        $mockHandler = $this->mockHttpClient([new Response(200, [], (string)json_encode(self::EVENT))]);

        $this->client->events()->update([
            'provider' => 'google',
            'calendarId' => 'primary',
            'eventId' => 'evt-1',
            'title' => 'Renamed',
        ]);

        $this->assertArrayNotHasKey('recurrence', $this->lastRequestBody($mockHandler));
    }

    public function testAReturnedRecurrenceCanBeSentBackOnUpdate(): void
    {
        $mockHandler = $this->mockHttpClient([new Response(200, [], (string)json_encode(['recurrence' => self::MASTER_RECURRENCE] + self::EVENT))]);
        $returned = EventRecurrence::fromArray(self::MASTER_RECURRENCE);

        $this->client->events()->update([
            'provider' => 'google',
            'calendarId' => 'primary',
            'eventId' => 'evt-1',
            'recurrence' => $returned,
        ]);

        $this->assertSame(self::MASTER_RECURRENCE, $this->lastRequestBody($mockHandler)['recurrence']);
    }

    public function testUpdateFollowingReturnsTheNewSeries(): void
    {
        $mockHandler = $this->mockHttpClient([
            new Response(200, [], (string)json_encode(['id' => 'series2', 'recurrence' => self::MASTER_RECURRENCE] + self::EVENT)),
        ]);

        $event = $this->client->events()->update([
            'provider' => 'google',
            'calendarId' => 'primary',
            'eventId' => 'occurrence3',
            'recurringEventId' => 'series1',
            'updateMode' => 'following',
            'title' => 'Standup (new)',
        ]);

        $this->assertSame('series2', $event->id);
        $this->assertNotNull($event->recurrence);
        $sent = $this->lastRequestBody($mockHandler);
        $this->assertSame('following', $sent['updateMode']);
        $this->assertSame('series1', $sent['recurringEventId']);
    }

    public function testRecurrenceBadRequestMapsToValidationErrorWithReason(): void
    {
        $this->mockHttpClient([
            new Response(400, [], (string)json_encode(['message' => 'count and until cannot both be set', 'code' => 'recurrence_invalid'])),
        ]);

        try {
            $this->client->events()->create([
                'provider' => 'google',
                'calendarId' => 'primary',
                'title' => 'x',
                'start' => '2027-03-09T10:00:00Z',
                'end' => '2027-03-09T11:00:00Z',
                'recurrence' => ['frequency' => 'DAILY', 'count' => 3, 'until' => '20271231T235959Z'],
            ]);
            $this->fail('ValidationError expected');
        } catch (ValidationError $e) {
            $this->assertSame('recurrence_invalid', $e->getReason());
            $this->assertSame('VALIDATION_ERROR', $e->getCodeString());
            $this->assertSame(400, $e->getCode());
            $this->assertSame('count and until cannot both be set', $e->getMessage());
        }
    }

    public function testBadRequestWithoutACodeHasNoReason(): void
    {
        $this->mockHttpClient([new Response(400, [], (string)json_encode(['message' => 'Event not found']))]);

        try {
            $this->client->events()->delete(['provider' => 'google', 'calendarId' => 'primary', 'eventId' => 'evt-1']);
            $this->fail('ValidationError expected');
        } catch (ValidationError $e) {
            $this->assertNull($e->getReason());
        }
    }

    public function testNonStringCodeIsNotAReason(): void
    {
        $this->mockHttpClient([new Response(400, [], (string)json_encode(['message' => 'bad', 'code' => 42]))]);

        try {
            $this->client->events()->delete(['provider' => 'google', 'calendarId' => 'primary', 'eventId' => 'evt-1']);
            $this->fail('ValidationError expected');
        } catch (ValidationError $e) {
            $this->assertNull($e->getReason());
        }
    }
}
