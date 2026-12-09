<?php

declare(strict_types=1);

namespace Mobiscroll\Connect\Exceptions;

class ValidationError extends MobiscrollConnectException
{
    /**
     * `$reason` is the API's error code when the response has one: `recurrence_invalid` (the recurrence rule
     * breaks RFC 5545) or `recurrence_unsupported` (the calendar provider cannot store the rule). `getCodeString()`
     * stays `VALIDATION_ERROR`.
     *
     * @param array<string, array<string>> $details
     */
    public function __construct(
        string $message = 'Validation failed',
        private array $details = [],
        private ?string $reason = null
    ) {
        parent::__construct($message, 'VALIDATION_ERROR', 400);
    }

    /**
     * @return array<string, array<string>>
     */
    public function getDetails(): array
    {
        return $this->details;
    }

    public function getReason(): ?string
    {
        return $this->reason;
    }
}
