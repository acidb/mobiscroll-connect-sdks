package mobiscroll

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net/http"

	"github.com/acidb/mobiscroll-connect-sdks/sdks/go/internal/querybuilder"
)

// eventsService groups the events endpoints.
type eventsService struct{ api *apiClient }

// List returns a paginated slice of events across the calendars selected by
// params. Pass nil for default behavior (events for all connected calendars,
// server-default page size). The CalendarIDs map is serialized as a single
// JSON-encoded query parameter (e.g. calendarIds={"google":["primary"]}),
// matching the wire format of the other SDKs. EventIDs is encoded the same
// way (eventIds={"google":{"ana@example.com":["abc123"]}}) and is sent whenever
// it is non-nil, including an empty map ({}), so the server rejects an empty
// filter instead of returning every event; see EventListParams for its rules.
func (s *eventsService) List(ctx context.Context, params *EventListParams) (*EventsListResponse, error) {
	qs := querybuilder.New()
	if params != nil {
		if len(params.CalendarIDs) > 0 {
			wire := make(map[string][]string, len(params.CalendarIDs))
			for k, v := range params.CalendarIDs {
				wire[string(k)] = v
			}
			encoded, err := json.Marshal(wire)
			if err != nil {
				return nil, fmt.Errorf("encode calendarIds: %w", err)
			}
			qs.Add("calendarIds", string(encoded))
		}
		if params.EventIDs != nil {
			wire := make(map[string]map[string][]string, len(params.EventIDs))
			for k, v := range params.EventIDs {
				wire[string(k)] = v
			}
			encoded, err := json.Marshal(wire)
			if err != nil {
				return nil, fmt.Errorf("encode eventIds: %w", err)
			}
			qs.Add("eventIds", string(encoded))
		}
		qs.Add("start", params.Start).
			Add("end", params.End).
			Add("pageSize", params.PageSize).
			Add("nextPageToken", params.NextPageToken).
			Add("singleEvents", params.SingleEvents).
			Add("includeCancelled", params.IncludeCancelled)
	}
	out := &EventsListResponse{}
	if err := s.api.do(ctx, http.MethodGet, "/events", qs.Encode(), nil, out); err != nil {
		return nil, err
	}
	return out, nil
}

// Create creates a new event and returns the server-assigned representation.
// Set Recurrence to create a recurring series; the returned event is its
// master, with Recurrence set (an *EventRecurrence). A rule that breaks RFC
// 5545, or that the calendar provider cannot store exactly, returns a
// *ValidationError whose Reason is "recurrence_invalid" or
// "recurrence_unsupported".
func (s *eventsService) Create(ctx context.Context, data *EventCreateData) (*CalendarEvent, error) {
	if data == nil {
		return nil, errors.New("mobiscroll: EventCreateData must not be nil")
	}
	out := &CalendarEvent{}
	if err := s.api.do(ctx, http.MethodPost, "/event", "", data, out); err != nil {
		return nil, err
	}
	return out, nil
}

// Update updates an existing event. EventID is required; non-zero fields are
// applied as patches.
//
// For an occurrence of a recurring series, set RecurringEventID and
// UpdateMode. UpdateMode "following" splits the series at the occurrence, and
// the returned event is the new series, with a new ID.
//
// Recurrence replaces the whole rule of a series, and nil keeps it.
// RemoveRecurrence removes it (the request body then has "recurrence":null),
// so the series becomes a single event. RemoveRecurrence together with a
// non-nil Recurrence returns a *ValidationError and sends no request. A rule
// the API rejects returns a *ValidationError whose Reason is
// "recurrence_invalid" or "recurrence_unsupported".
func (s *eventsService) Update(ctx context.Context, data *EventUpdateData) (*CalendarEvent, error) {
	if data == nil {
		return nil, errors.New("mobiscroll: EventUpdateData must not be nil")
	}
	var body any = data
	if data.RemoveRecurrence {
		if data.Recurrence != nil {
			return nil, &ValidationError{Message: "mobiscroll: EventUpdateData.RemoveRecurrence and Recurrence cannot be combined"}
		}
		// The outer Recurrence shadows the embedded one, so exactly one
		// "recurrence":null is written next to the unchanged fields.
		body = struct {
			EventUpdateData
			Recurrence json.RawMessage `json:"recurrence"`
		}{*data, json.RawMessage("null")}
	}
	out := &CalendarEvent{}
	if err := s.api.do(ctx, http.MethodPut, "/event", "", body, out); err != nil {
		return nil, err
	}
	return out, nil
}

// Delete deletes an event (or a slice of a recurring series, when
// RecurringEventID + DeleteMode are set).
func (s *eventsService) Delete(ctx context.Context, params *EventDeleteParams) error {
	if params == nil {
		return errors.New("mobiscroll: EventDeleteParams must not be nil")
	}
	qs := querybuilder.New().
		Add("provider", string(params.Provider)).
		Add("calendarId", params.CalendarID).
		Add("eventId", params.EventID).
		Add("recurringEventId", params.RecurringEventID).
		Add("deleteMode", params.DeleteMode).
		Encode()
	return s.api.do(ctx, http.MethodDelete, "/event", qs, nil, nil)
}
