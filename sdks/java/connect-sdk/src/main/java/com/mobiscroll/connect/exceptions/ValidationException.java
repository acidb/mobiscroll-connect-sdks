package com.mobiscroll.connect.exceptions;

import com.fasterxml.jackson.databind.JsonNode;

/** Thrown on HTTP 400 / 422 — request payload was rejected by the server. */
public class ValidationException extends MobiscrollConnectException {

    private static final long serialVersionUID = 1L;

    private final transient JsonNode details;
    private final String reason;

    public ValidationException(String message, JsonNode details) {
        this(message, details, null);
    }

    /** Same as {@link #ValidationException(String, JsonNode)}, with the API's error {@code code} as the reason. */
    public ValidationException(String message, JsonNode details, String reason) {
        super(message);
        this.details = details;
        this.reason = reason;
    }

    /** Raw {@code details} field from the server error body, or {@code null} if not present. */
    public JsonNode getDetails() {
        return details;
    }

    /**
     * The API's error {@code code} when the response has one as a string, otherwise {@code null}:
     * {@code "recurrence_invalid"} (the recurrence rule breaks RFC 5545) or {@code "recurrence_unsupported"}
     * (the calendar provider cannot store the rule). Available from version 1.8.0.
     */
    public String getReason() {
        return reason;
    }
}
