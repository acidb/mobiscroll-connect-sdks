<?php

declare(strict_types=1);

namespace Mobiscroll\Connect;

/**
 * @property-read array<string, mixed> $attendees
 * @property-read array<string, mixed> $custom
 */
class CalendarEvent
{
    /**
     * @param array<string, mixed> $original
     * @param array<string, mixed>|null $attendees
     * @param array<string, mixed>|null $custom
     * @param array<string, mixed>|null $conferenceData provider-specific conference metadata; keys vary per provider
     * @param string|null $lastModified ISO 8601 timestamp of the last modification
     * @param EventRecurrence|null $recurrence set on a series master: its rule, with `exceptions` and `lossy`; `null` on
     *   occurrences and single events. `recurringEventId` is set on an occurrence: the ID of its series. Masters come
     *   from lists with `singleEvents` `false`, `eventIds` lookups with `singleEvents` `false`, `create()`, `update()`
     *   and webhook deliveries. With `updateMode` `'following'` on an occurrence, `update()` returns the new series,
     *   which has a new ID
     */
    public function __construct(
        public readonly string $provider,
        public readonly string $id,
        public readonly string $calendarId,
        public readonly string $title,
        public readonly \DateTime $start,
        public readonly \DateTime $end,
        public readonly bool $allDay,
        public readonly ?string $recurringEventId = null,
        public readonly ?string $color = null,
        public readonly ?string $location = null,
        public readonly ?array $attendees = null,
        public readonly ?array $custom = null,
        public readonly ?string $conference = null,
        public readonly ?string $availability = null,
        public readonly ?string $privacy = null,
        public readonly ?string $status = null,
        public readonly ?string $link = null,
        public readonly array $original = [],
        public readonly ?string $description = null,
        public readonly ?array $conferenceData = null,
        public readonly ?string $lastModified = null,
        public readonly ?EventRecurrence $recurrence = null,
    ) {
    }

    /**
     * @param array<string, mixed> $data
     */
    public static function fromArray(array $data): self
    {
        return new self(
            $data['provider'] ?? throw new \InvalidArgumentException('provider is required'),
            $data['id'] ?? throw new \InvalidArgumentException('id is required'),
            $data['calendarId'] ?? throw new \InvalidArgumentException('calendarId is required'),
            $data['title'] ?? '',
            new \DateTime($data['start'] ?? 'now'),
            new \DateTime($data['end'] ?? 'now'),
            $data['allDay'] ?? false,
            $data['recurringEventId'] ?? null,
            $data['color'] ?? null,
            $data['location'] ?? null,
            $data['attendees'] ?? null,
            $data['custom'] ?? null,
            $data['conference'] ?? null,
            $data['availability'] ?? null,
            $data['privacy'] ?? null,
            $data['status'] ?? null,
            $data['link'] ?? null,
            $data['original'] ?? [],
            $data['description'] ?? null,
            $data['conferenceData'] ?? null,
            $data['lastModified'] ?? null,
            is_array($data['recurrence'] ?? null) ? EventRecurrence::fromArray($data['recurrence']) : null,
        );
    }
}
