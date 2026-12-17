<?php

declare(strict_types=1);

namespace Mobiscroll\Connect;

class EventsListResponse
{
    /**
     * @param CalendarEvent[] $events
     * @param array<string, string>|null $info One message per provider queried for the page, keyed by provider
     *   name: whether it returned events, or its error. With `eventIds`, a calendar no connected account can read
     *   is its provider's error (that calendar's ids are then left out of `events`). Connect sends it in every
     *   response from 1.8.0 on; `null` when absent (an older server)
     */
    public function __construct(
        public readonly array $events,
        public readonly ?int $pageSize = null,
        public readonly ?string $nextPageToken = null,
        public readonly ?array $info = null,
    ) {
    }

    /**
     * @param array<string, mixed> $data
     */
    public static function fromArray(array $data): self
    {
        $events = array_map(
            fn(array $event) => CalendarEvent::fromArray($event),
            $data['events'] ?? []
        );

        return new self(
            $events,
            $data['pageSize'] ?? null,
            $data['nextPageToken'] ?? null,
            isset($data['info']) && is_array($data['info']) ? $data['info'] : null,
        );
    }
}
