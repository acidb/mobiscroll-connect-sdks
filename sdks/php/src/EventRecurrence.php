<?php

declare(strict_types=1);

namespace Mobiscroll\Connect;

/**
 * The rule of a recurring series as the API returns it, on series masters (`recurrence` of a
 * `CalendarEvent`). Occurrences have none; their `recurringEventId` names the series.
 *
 * It can be sent back as the `recurrence` of `events()->update()`: the same rule leaves the series and
 * its exceptions untouched, and `exceptions` and `lossy` are ignored on write. `toArray()` and
 * `jsonSerialize()` give the wire format.
 *
 * `frequency` is `null` for a rule repeating more often than daily (made outside Connect); `lossy` is then `true`.
 *
 * `exceptions` holds the original start of every deleted or changed occurrence of the whole series,
 * `YYYYMMDDTHHMMSSZ` in UTC (UTC midnight for an all-day series), ascending, kept as the strings the
 * API sends; `[]` when there are none.
 *
 * `lossy` is `true` when the provider's rule has a part no field describes (the full rule is in the
 * event's `original`), or when `exceptions` may be incomplete because the series could not be read.
 * Updating with a recurrence whose `lossy` is `true` is rejected with a `ValidationError`.
 */
class EventRecurrence implements \JsonSerializable
{
    /**
     * @param string|null $frequency 'DAILY', 'WEEKLY', 'MONTHLY' or 'YEARLY'
     * @param string|null $until `YYYYMMDDTHHMMSSZ` in UTC, or a date, `YYYYMMDD`
     * @param string[]|null $byDay weekday codes ('MO'..'SU'); in a monthly or yearly rule with an ordinal, e.g. '2TU' or '-1FR'
     * @param int[]|null $byMonthDay
     * @param int[]|null $byMonth
     * @param int[]|null $bySetPos positions that pick occurrences from the set the other `by` fields select in each period, e.g. `[-1]` for the last
     * @param string|null $weekStart first day of the week, 'MO'..'SU'
     * @param string[] $exceptions
     */
    public function __construct(
        public readonly ?string $frequency = null,
        public readonly ?int $interval = null,
        public readonly ?int $count = null,
        public readonly ?string $until = null,
        public readonly ?array $byDay = null,
        public readonly ?array $byMonthDay = null,
        public readonly ?array $byMonth = null,
        public readonly ?array $bySetPos = null,
        public readonly ?string $weekStart = null,
        public readonly array $exceptions = [],
        public readonly bool $lossy = false,
    ) {
    }

    /**
     * Unknown fields are ignored.
     *
     * @param array<string, mixed> $data
     */
    public static function fromArray(array $data): self
    {
        $list = static fn (string $key): ?array => is_array($data[$key] ?? null) ? array_values($data[$key]) : null;
        $string = static fn (string $key): ?string => is_string($data[$key] ?? null) ? $data[$key] : null;
        $int = static fn (string $key): ?int => is_int($data[$key] ?? null) ? $data[$key] : null;

        return new self(
            $string('frequency'),
            $int('interval'),
            $int('count'),
            $string('until'),
            $list('byDay'),
            $list('byMonthDay'),
            $list('byMonth'),
            $list('bySetPos'),
            $string('weekStart'),
            array_map('strval', $list('exceptions') ?? []),
            ($data['lossy'] ?? false) === true,
        );
    }

    /**
     * The recurrence in the API's wire format; fields that are `null` are left out.
     *
     * @return array<string, mixed>
     */
    public function toArray(): array
    {
        $wire = [
            'frequency' => $this->frequency,
            'interval' => $this->interval,
            'count' => $this->count,
            'until' => $this->until,
            'byDay' => $this->byDay,
            'byMonthDay' => $this->byMonthDay,
            'byMonth' => $this->byMonth,
            'bySetPos' => $this->bySetPos,
            'weekStart' => $this->weekStart,
        ];
        $out = array_filter($wire, static fn (mixed $value): bool => $value !== null);
        $out['exceptions'] = $this->exceptions;
        $out['lossy'] = $this->lossy;

        return $out;
    }

    /**
     * @return array<string, mixed>
     */
    public function jsonSerialize(): array
    {
        return $this->toArray();
    }
}
