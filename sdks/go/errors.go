package mobiscroll

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"strconv"
)

// MobiscrollError is the interface implemented by every typed SDK error.
// Use errors.As to extract the concrete type:
//
//	var ve *mobiscroll.ValidationError
//	if errors.As(err, &ve) { fmt.Println(ve.Details) }
type MobiscrollError interface {
	error
	Code() string
}

// AuthenticationError is returned for HTTP 401 and 403 responses (after
// token-refresh + retry has been attempted on 401).
type AuthenticationError struct{ Message string }

func (e *AuthenticationError) Error() string { return e.Message }
func (*AuthenticationError) Code() string    { return "AUTHENTICATION_ERROR" }

// CalendarPermissionError is returned when no connected account has the calendar
// access the request needs.
//
// The user completed sign-in but did not grant the calendar permission — Google's
// consent screen presents it as a separate checkbox. This cannot be repaired
// server-side, because providers only issue permissions at consent time: the
// accounts in Accounts have to run the connect flow again and allow access.
//
// It unwraps to an *AuthenticationError, so existing
// errors.As(err, &authErr) checks keep matching.
type CalendarPermissionError struct {
	Message  string
	Accounts []BlockedAccount
}

func (e *CalendarPermissionError) Error() string { return e.Message }
func (*CalendarPermissionError) Code() string    { return "CALENDAR_PERMISSION_REQUIRED" }
func (e *CalendarPermissionError) Unwrap() error { return &AuthenticationError{Message: e.Message} }

// NotFoundError is returned for HTTP 404 responses.
type NotFoundError struct{ Message string }

func (e *NotFoundError) Error() string { return e.Message }
func (*NotFoundError) Code() string    { return "NOT_FOUND_ERROR" }

// ValidationError is returned for HTTP 400 and 422 responses. Details holds
// the raw "details" field from the API error payload, if present.
//
// Reason is the API's error code ("code" in the error payload) when the
// response has one as a string, otherwise empty: "recurrence_invalid" (the
// recurrence rule breaks RFC 5545) or "recurrence_unsupported" (the calendar
// provider cannot store the rule). Code() stays "VALIDATION_ERROR". Reason is
// available from version 1.8.0.
type ValidationError struct {
	Message string
	Details json.RawMessage
	Reason  string
}

func (e *ValidationError) Error() string { return e.Message }
func (*ValidationError) Code() string    { return "VALIDATION_ERROR" }

// RateLimitError is returned for HTTP 429 responses. RetryAfter is parsed from
// the Retry-After header (in seconds) when present.
type RateLimitError struct {
	Message    string
	RetryAfter int
}

func (e *RateLimitError) Error() string { return e.Message }
func (*RateLimitError) Code() string    { return "RATE_LIMIT_ERROR" }

// ServerError is returned for HTTP 5xx responses.
type ServerError struct {
	Message    string
	StatusCode int
}

func (e *ServerError) Error() string { return e.Message }
func (*ServerError) Code() string    { return "SERVER_ERROR" }

// NetworkError wraps a transport-level error (timeout, DNS failure, reset).
type NetworkError struct {
	Message string
	Err     error
}

func (e *NetworkError) Error() string {
	if e.Err != nil {
		return e.Message + ": " + e.Err.Error()
	}
	return e.Message
}
func (e *NetworkError) Unwrap() error { return e.Err }
func (*NetworkError) Code() string    { return "NETWORK_ERROR" }

// WebhookVerificationReason says why a webhook delivery failed verification.
type WebhookVerificationReason string

// Reasons reported by WebhookVerificationError.
const (
	// WebhookMissingHeaders: webhook-id, webhook-timestamp or webhook-signature is missing or empty.
	WebhookMissingHeaders WebhookVerificationReason = "missing_headers"
	// WebhookInvalidTimestamp: webhook-timestamp is not a Unix time in seconds.
	WebhookInvalidTimestamp WebhookVerificationReason = "invalid_timestamp"
	// WebhookTimestampOutOfTolerance: webhook-timestamp is too far from the current time.
	WebhookTimestampOutOfTolerance WebhookVerificationReason = "timestamp_out_of_tolerance"
	// WebhookNoPublicKeys: no valid public key was available to verify against.
	WebhookNoPublicKeys WebhookVerificationReason = "no_public_keys"
	// WebhookNoMatchingSignature: no v1a signature verified against any public key.
	WebhookNoMatchingSignature WebhookVerificationReason = "no_matching_signature"
	// WebhookInvalidPayload: the verified body is not valid JSON.
	WebhookInvalidPayload WebhookVerificationReason = "invalid_payload"
)

// WebhookVerificationError is returned when a webhook delivery fails
// verification. Do not process the delivery. Reason says why it failed:
// respond with 503 when it is WebhookNoPublicKeys (the keys could not be
// fetched, so Connect retries) and with 401 otherwise.
type WebhookVerificationError struct {
	Message string
	Reason  WebhookVerificationReason
}

func (e *WebhookVerificationError) Error() string { return e.Message }
func (*WebhookVerificationError) Code() string    { return "WEBHOOK_VERIFICATION_ERROR" }

// genericError is the fallback for unmapped status codes.
type genericError struct {
	Message    string
	StatusCode int
}

func (e *genericError) Error() string { return e.Message }
func (*genericError) Code() string    { return "MOBISCROLL_ERROR" }

// mapResponseError reads the response body and maps the status code to a
// typed SDK error. The body is fully consumed (so the caller need not close it).
func mapResponseError(resp *http.Response) error {
	body, _ := io.ReadAll(resp.Body)
	_ = resp.Body.Close()

	msg, details := extractMessage(body, resp.Status, resp.StatusCode)

	switch resp.StatusCode {
	case http.StatusUnauthorized, http.StatusForbidden:
		// A 403 the caller can act on: the account connected but never granted
		// calendar access, so it gets its own type naming the accounts.
		if resp.StatusCode == http.StatusForbidden {
			if accounts, ok := parseCalendarPermission(body); ok {
				return &CalendarPermissionError{Message: msg, Accounts: accounts}
			}
		}
		return &AuthenticationError{Message: msg}
	case http.StatusNotFound:
		return &NotFoundError{Message: msg}
	case http.StatusBadRequest, http.StatusUnprocessableEntity:
		return &ValidationError{Message: msg, Details: details, Reason: extractReason(body)}
	case http.StatusTooManyRequests:
		retry := 0
		if h := resp.Header.Get("Retry-After"); h != "" {
			retry, _ = strconv.Atoi(h)
		}
		return &RateLimitError{Message: msg, RetryAfter: retry}
	}

	if resp.StatusCode >= 500 && resp.StatusCode < 600 {
		return &ServerError{Message: msg, StatusCode: resp.StatusCode}
	}
	return &genericError{Message: msg, StatusCode: resp.StatusCode}
}

// parseCalendarPermission reports whether the body is a calendar_permission_required
// error, along with the accounts that must reconnect.
func parseCalendarPermission(body []byte) ([]BlockedAccount, bool) {
	var parsed struct {
		Code     string           `json:"code"`
		Accounts []BlockedAccount `json:"accounts"`
	}
	if len(body) == 0 || json.Unmarshal(body, &parsed) != nil {
		return nil, false
	}
	if parsed.Code != "calendar_permission_required" {
		return nil, false
	}
	return parsed.Accounts, true
}

// extractReason returns the "code" of a JSON error payload when it is a
// string, otherwise "".
func extractReason(body []byte) string {
	var parsed struct {
		Code json.RawMessage `json:"code"`
	}
	if len(body) == 0 || json.Unmarshal(body, &parsed) != nil {
		return ""
	}
	var reason string
	if json.Unmarshal(parsed.Code, &reason) != nil {
		return ""
	}
	return reason
}

// extractMessage pulls a human-readable message and the optional details field
// out of a JSON error payload. Falls back to the HTTP status text.
func extractMessage(body []byte, status string, code int) (string, json.RawMessage) {
	var parsed struct {
		Message string          `json:"message"`
		Error   string          `json:"error"`
		Details json.RawMessage `json:"details"`
	}
	if len(body) > 0 && json.Unmarshal(body, &parsed) == nil {
		switch {
		case parsed.Message != "":
			return parsed.Message, parsed.Details
		case parsed.Error != "":
			return parsed.Error, parsed.Details
		}
	}
	if status != "" {
		return status, nil
	}
	return fmt.Sprintf("HTTP %d", code), nil
}

// wrapNetwork converts a transport-level error into a *NetworkError, keeping
// the original chain intact via Unwrap.
func wrapNetwork(err error) error {
	if err == nil {
		return nil
	}
	// already wrapped → return as-is
	var ne *NetworkError
	if errors.As(err, &ne) {
		return err
	}
	return &NetworkError{Message: "network error", Err: err}
}
