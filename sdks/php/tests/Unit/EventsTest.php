<?php

declare(strict_types=1);

namespace Mobiscroll\Connect\Tests\Unit;

use Mobiscroll\Connect\{CalendarEvent, EventRecurrence, EventsListResponse};

class EventsTest extends BaseTestCase
{
    public function testEventFromArray(): void
    {
        $data = [
            'provider' => 'google',
            'id' => 'event-123',
            'calendarId' => 'cal-123',
            'title' => 'Test Event',
            'start' => '2024-01-15T10:00:00Z',
            'end' => '2024-01-15T11:00:00Z',
            'allDay' => false,
            'location' => 'Office',
            'original' => [],
        ];

        $event = CalendarEvent::fromArray($data);

        $this->assertEquals('google', $event->provider);
        $this->assertEquals('event-123', $event->id);
        $this->assertEquals('cal-123', $event->calendarId);
        $this->assertEquals('Test Event', $event->title);
        $this->assertEquals('Office', $event->location);
        $this->assertFalse($event->allDay);
        $this->assertInstanceOf(\DateTime::class, $event->start);
        $this->assertInstanceOf(\DateTime::class, $event->end);
    }

    public function testEventFromArrayWithOptionalFields(): void
    {
        $data = [
            'provider' => 'microsoft',
            'id' => 'event-456',
            'calendarId' => 'cal-456',
            'title' => 'Optional Fields Event',
            'start' => '2024-06-01T09:00:00Z',
            'end' => '2024-06-01T10:00:00Z',
            'allDay' => false,
            'recurringEventId' => 'series-789',
            'color' => '#FF0000',
            'attendees' => [['email' => 'user@example.com']],
            'custom' => ['externalId' => 'ext-123'],
            'conference' => 'https://meet.google.com/abc',
            'availability' => 'busy',
            'privacy' => 'private',
            'status' => 'confirmed',
            'link' => 'https://calendar.google.com/event?eid=123',
            'original' => [],
        ];

        $event = CalendarEvent::fromArray($data);

        $this->assertEquals('series-789', $event->recurringEventId);
        $this->assertEquals('#FF0000', $event->color);
        $this->assertEquals([['email' => 'user@example.com']], $event->attendees);
        $this->assertEquals(['externalId' => 'ext-123'], $event->custom);
        $this->assertEquals('https://meet.google.com/abc', $event->conference);
        $this->assertEquals('busy', $event->availability);
        $this->assertEquals('private', $event->privacy);
        $this->assertEquals('confirmed', $event->status);
        $this->assertEquals('https://calendar.google.com/event?eid=123', $event->link);
    }

    public function testEventFromArrayWithDescriptionConferenceDataAndLastModified(): void
    {
        $event = CalendarEvent::fromArray([
            'provider' => 'google',
            'id' => 'event-789',
            'calendarId' => 'primary',
            'title' => 'Standup',
            'start' => '2024-06-01T09:00:00Z',
            'end' => '2024-06-01T09:15:00Z',
            'description' => 'Weekly team sync',
            'conference' => 'https://meet.google.com/abc-defg-hij',
            'conferenceData' => ['provider' => 'google-meet', 'conferenceId' => 'abc-defg-hij'],
            'lastModified' => '2026-03-10T13:36:08.000Z',
        ]);

        $this->assertEquals('Weekly team sync', $event->description);
        $this->assertEquals('google-meet', $event->conferenceData['provider'] ?? null);
        $this->assertEquals('2026-03-10T13:36:08.000Z', $event->lastModified);
    }

    public function testEventOptionalExtrasDefaultToNull(): void
    {
        $event = CalendarEvent::fromArray([
            'provider' => 'google',
            'id' => 'event-000',
            'calendarId' => 'primary',
        ]);

        $this->assertNull($event->description);
        $this->assertNull($event->conferenceData);
        $this->assertNull($event->lastModified);
    }

    public function testEventMissingRequiredFields(): void
    {
        $this->expectException(\InvalidArgumentException::class);

        CalendarEvent::fromArray([
            'title' => 'Test Event',
        ]);
    }

    public function testEventsListResponseFromArray(): void
    {
        $data = [
            'events' => [
                [
                    'provider' => 'google',
                    'id' => 'event-1',
                    'calendarId' => 'cal-123',
                    'title' => 'Event 1',
                    'start' => '2024-01-15T10:00:00Z',
                    'end' => '2024-01-15T11:00:00Z',
                    'allDay' => false,
                    'original' => [],
                ],
            ],
            'pageSize' => 20,
            'nextPageToken' => 'token-456',
        ];

        $response = EventsListResponse::fromArray($data);

        $this->assertCount(1, $response->events);
        $this->assertEquals(20, $response->pageSize);
        $this->assertEquals('token-456', $response->nextPageToken);
        $this->assertInstanceOf(CalendarEvent::class, $response->events[0]);
        $this->assertEquals('Event 1', $response->events[0]->title);
    }

    public function testEventsListResponseWithNoNextPageToken(): void
    {
        $data = [
            'events' => [],
            'pageSize' => 50,
        ];

        $response = EventsListResponse::fromArray($data);

        $this->assertCount(0, $response->events);
        $this->assertEquals(50, $response->pageSize);
        $this->assertNull($response->nextPageToken);
    }

    public function testEventsListResponseIgnoresFieldsThisSdkVersionDoesNotKnow(): void
    {
        $response = EventsListResponse::fromArray([
            'events' => [
                [
                    'provider' => 'zoho',
                    'id' => 'evt-1',
                    'calendarId' => 'cal-1',
                    'title' => 'Planning',
                    'start' => '2026-11-04T09:00:00.000Z',
                    'end' => '2026-11-04T10:00:00.000Z',
                    'allDay' => false,
                    'futureField' => 'x',
                ],
            ],
            'pageSize' => 1,
            'futureListField' => 5,
        ]);

        $this->assertCount(1, $response->events);
        $this->assertSame('evt-1', $response->events[0]->id);
        $this->assertSame('zoho', $response->events[0]->provider);
    }

    public function testEventListParamsBuildCorrectQueryViaReflection(): void
    {
        $start = new \DateTime('2024-01-01T00:00:00Z');
        $end = new \DateTime('2024-01-31T23:59:59Z');

        $params = [
            'start' => $start,
            'end' => $end,
            'calendarIds' => ['google' => ['primary', 'work@company.com']],
            'pageSize' => 50,
            'singleEvents' => true,
            'nextPageToken' => 'abc123',
        ];

        // Access the private buildListQuery method via reflection
        $eventsResource = $this->client->events();
        $ref = new \ReflectionObject($eventsResource);
        $method = $ref->getMethod('buildListQuery');

        $query = $method->invoke($eventsResource, $params);

        $this->assertSame('2024-01-01T00:00:00Z', $query['start']);
        $this->assertSame('2024-01-31T23:59:59Z', $query['end']);
        $this->assertSame('50', $query['pageSize']);
        $this->assertSame('true', $query['singleEvents']);
        $this->assertSame('abc123', $query['nextPageToken']);
        $this->assertArrayHasKey('calendarIds', $query);
        $decoded = json_decode($query['calendarIds'], true);
        $this->assertEquals(['primary', 'work@company.com'], $decoded['google']);
    }

    public function testEventListPageSizeCappedAt1000(): void
    {
        $eventsResource = $this->client->events();
        $ref = new \ReflectionObject($eventsResource);
        $method = $ref->getMethod('buildListQuery');

        $query = $method->invoke($eventsResource, ['pageSize' => 5000]);

        $this->assertSame('1000', $query['pageSize']);
    }

    public function testEventListSingleEventsFalse(): void
    {
        $eventsResource = $this->client->events();
        $ref = new \ReflectionObject($eventsResource);
        $method = $ref->getMethod('buildListQuery');

        $query = $method->invoke($eventsResource, ['singleEvents' => false]);

        $this->assertSame('false', $query['singleEvents']);
    }

    /**
     * @param array<string, mixed> $params
     * @return array<string, string>
     */
    private function listQuery(array $params): array
    {
        $eventsResource = $this->client->events();
        $method = (new \ReflectionObject($eventsResource))->getMethod('buildListQuery');

        /** @var array<string, string> $query */
        $query = $method->invoke($eventsResource, $params);
        return $query;
    }

    public function testEventListSendsEventIdsJsonEncoded(): void
    {
        $eventIds = [
            'google' => ['ana@example.com' => ['abc123', 'def456']],
            'microsoft' => ['AAMk' => ['x1']],
        ];

        $query = $this->listQuery(['eventIds' => $eventIds]);

        $this->assertSame(['eventIds'], array_keys($query));
        $this->assertSame($eventIds, json_decode($query['eventIds'], true));
    }

    public function testEventListSendsEventIdsWithSingleEventsFalse(): void
    {
        $query = $this->listQuery([
            'eventIds' => ['google' => ['ana@example.com' => ['abc123']]],
            'singleEvents' => false,
        ]);

        $this->assertSame('false', $query['singleEvents']);
        $this->assertSame(
            ['google' => ['ana@example.com' => ['abc123']]],
            json_decode($query['eventIds'], true),
        );
        $this->assertArrayNotHasKey('calendarIds', $query);
    }

    public function testEventListSendsIncludeCancelledTrueAndFalse(): void
    {
        $this->assertSame('true', $this->listQuery(['includeCancelled' => true])['includeCancelled']);
        $this->assertSame('false', $this->listQuery(['includeCancelled' => false])['includeCancelled']);
    }

    public function testEventListOmitsIncludeCancelledAndEventIdsWhenUnset(): void
    {
        $query = $this->listQuery(['singleEvents' => true, 'includeCancelled' => null, 'eventIds' => null]);

        $this->assertSame(['singleEvents' => 'true'], $query);
        $this->assertSame([], $this->listQuery([]));
    }

    public function testEventsListResponseReadsInfo(): void
    {
        $response = EventsListResponse::fromArray([
            'events' => [],
            'info' => ['google' => 'No connected account can read calendar ana@example.com'],
        ]);

        $this->assertSame(
            ['google' => 'No connected account can read calendar ana@example.com'],
            $response->info,
        );
    }

    public function testEventsListResponseInfoIsNullWhenAbsent(): void
    {
        $this->assertNull(EventsListResponse::fromArray(['events' => []])->info);
    }

    public function testEventRecurrenceFromArrayKeepsExceptionsAsStrings(): void
    {
        $recurrence = EventRecurrence::fromArray([
            'frequency' => 'MONTHLY',
            'interval' => 2,
            'byDay' => ['2TU'],
            'bySetPos' => [1],
            'weekStart' => 'SU',
            'exceptions' => ['20270427T080000Z'],
            'lossy' => true,
            'somethingNew' => 'ignored',
        ]);

        $this->assertSame('MONTHLY', $recurrence->frequency);
        $this->assertSame(2, $recurrence->interval);
        $this->assertSame(['2TU'], $recurrence->byDay);
        $this->assertSame([1], $recurrence->bySetPos);
        $this->assertSame('SU', $recurrence->weekStart);
        $this->assertSame(['20270427T080000Z'], $recurrence->exceptions);
        $this->assertTrue($recurrence->lossy);
        $this->assertNull($recurrence->count);
        $this->assertNull($recurrence->until);
        $this->assertNull($recurrence->byMonthDay);
        $this->assertNull($recurrence->byMonth);
    }

    public function testEventRecurrenceWithoutFrequencyOrExceptions(): void
    {
        $recurrence = EventRecurrence::fromArray(['lossy' => true]);

        $this->assertNull($recurrence->frequency);
        $this->assertSame([], $recurrence->exceptions);
        $this->assertTrue($recurrence->lossy);
        $this->assertFalse(EventRecurrence::fromArray([])->lossy);
    }

    public function testEventRecurrenceToArrayLeavesOutNullFields(): void
    {
        $recurrence = new EventRecurrence(frequency: 'WEEKLY', byDay: ['MO'], exceptions: ['20270427T080000Z']);

        $this->assertSame(
            ['frequency' => 'WEEKLY', 'byDay' => ['MO'], 'exceptions' => ['20270427T080000Z'], 'lossy' => false],
            $recurrence->toArray(),
        );
        $this->assertSame($recurrence->toArray(), $recurrence->jsonSerialize());
        $this->assertSame(
            '{"frequency":"WEEKLY","byDay":["MO"],"exceptions":["20270427T080000Z"],"lossy":false}',
            json_encode($recurrence),
        );
    }

    public function testSeriesMasterHasRecurrenceAndOccurrenceHasNone(): void
    {
        $master = CalendarEvent::fromArray([
            'provider' => 'microsoft',
            'id' => 'series1',
            'calendarId' => 'cal1',
            'title' => 'Standup',
            'start' => '2027-03-16T08:00:00Z',
            'end' => '2027-03-16T08:15:00Z',
            'recurrence' => ['frequency' => 'MONTHLY', 'exceptions' => ['20270427T080000Z'], 'lossy' => false],
        ]);
        $occurrence = CalendarEvent::fromArray([
            'provider' => 'microsoft',
            'id' => 'occ1',
            'calendarId' => 'cal1',
            'recurringEventId' => 'series1',
        ]);

        $this->assertInstanceOf(EventRecurrence::class, $master->recurrence);
        $this->assertSame(['20270427T080000Z'], $master->recurrence->exceptions);
        $this->assertNull($occurrence->recurrence);
        $this->assertSame('series1', $occurrence->recurringEventId);
    }

    public function testEventsListResponseParsesTheRecurrenceOfMasters(): void
    {
        $response = EventsListResponse::fromArray(['events' => [
            [
                'provider' => 'google',
                'id' => 'series1',
                'calendarId' => 'cal1',
                'recurrence' => ['frequency' => 'DAILY', 'exceptions' => [], 'lossy' => false],
            ],
            ['provider' => 'google', 'id' => 'occ1', 'calendarId' => 'cal1', 'recurringEventId' => 'series1'],
        ]]);

        $this->assertSame('DAILY', $response->events[0]->recurrence?->frequency);
        $this->assertNull($response->events[1]->recurrence);
    }

    public function testEventsListReturnsTheRecurrenceOfMastersAsArrays(): void
    {
        $mockHandler = new \GuzzleHttp\Handler\MockHandler([new \GuzzleHttp\Psr7\Response(200, [], (string)json_encode(['events' => [
            ['provider' => 'google', 'id' => 'series1', 'recurrence' => ['frequency' => 'DAILY', 'exceptions' => ['20270427T080000Z'], 'lossy' => false]],
            ['provider' => 'google', 'id' => 'occ1', 'recurringEventId' => 'series1'],
        ]]))]);
        $httpClient = new \GuzzleHttp\Client(['handler' => \GuzzleHttp\HandlerStack::create($mockHandler)]);
        $apiClient = (new \ReflectionObject($this->client))->getProperty('apiClient')->getValue($this->client);
        $this->assertNotNull($apiClient);
        (new \ReflectionObject($apiClient))->getProperty('httpClient')->setValue($apiClient, $httpClient);

        $result = $this->client->events()->list(['singleEvents' => false]);

        $this->assertSame(['20270427T080000Z'], $result['events'][0]['recurrence']['exceptions']);
        $this->assertFalse($result['events'][0]['recurrence']['lossy']);
        $this->assertArrayNotHasKey('recurrence', $result['events'][1]);
    }
}
