package mobiscroll_test

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"testing"
	"time"

	mobiscroll "github.com/acidb/mobiscroll-connect-sdks/sdks/go"
	"github.com/acidb/mobiscroll-connect-sdks/sdks/go/testsupport"
)

// These tests use only identifiers that exist in Go SDK 1.7.x: they pin the
// behaviour of existing inputs, so they pass before and after the recurrence
// changes of 1.8.0. The golden strings are the output of 1.7.x.
const (
	goldenUpdateFull = `{"provider":"google","calendarId":"c1","eventId":"occ","recurringEventId":"ser","updateMode":"following","title":"T \u003c\u0026\u003e","description":"D","location":"L","start":"2027-03-09T10:00:00Z","end":"2027-03-09T11:00:00Z","allDay":false,"attendees":["a@x.com"],"recurrence":{"frequency":"MONTHLY","interval":2,"count":5,"until":"20271231T000000Z","byDay":["2TU","-1FR"],"byMonthDay":[1,2],"byMonth":[3]},"custom":{"k":"v"},"availability":"busy","privacy":"private","status":"confirmed","conference":"https://m.example/x","conferenceData":{"autoGenerate":true,"provider":"google"}}`
	goldenUpdateMin  = `{"provider":"google","calendarId":"c","eventId":"e"}`
	goldenCreate     = `{"provider":"google","calendarId":"c1","title":"T","start":"2027-03-09T10:00:00Z","end":"2027-03-09T11:00:00Z","recurrence":{"frequency":"WEEKLY","byDay":["MO"]}}`
)

func legacyUpdateData() *mobiscroll.EventUpdateData {
	start := time.Date(2027, 3, 9, 10, 0, 0, 0, time.UTC)
	end := start.Add(time.Hour)
	return &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c1", EventID: "occ", RecurringEventID: "ser", UpdateMode: "following",
		Title: "T <&>", Description: "D", Location: "L", Start: &start, End: &end, AllDay: mobiscroll.Ptr(false),
		Attendees: []string{"a@x.com"},
		Recurrence: &mobiscroll.RecurrenceRule{
			Frequency: "MONTHLY", Interval: mobiscroll.Ptr(2), Count: mobiscroll.Ptr(5), Until: "20271231T000000Z",
			ByDay: []string{"2TU", "-1FR"}, ByMonthDay: []int{1, 2}, ByMonth: []int{3},
		},
		Custom: map[string]any{"k": "v"}, Availability: "busy", Privacy: "private", Status: "confirmed",
		Conference:     "https://m.example/x",
		ConferenceData: &mobiscroll.EventConferenceData{AutoGenerate: mobiscroll.Ptr(true), Provider: "google"},
	}
}

func newWriteTestClient(t *testing.T, responses ...string) (*mobiscroll.Client, *testsupport.MockServer) {
	t.Helper()
	srv := testsupport.NewMockServer(t)
	for _, r := range responses {
		srv.EnqueueJSON(r)
	}
	c := mobiscroll.NewClient("id", "secret", "https://app/cb", mobiscroll.WithBaseURL(srv.URL+"/api"))
	c.SetCredentials(&mobiscroll.TokenResponse{AccessToken: "at"})
	return c, srv
}

func TestEventUpdateData_ExistingInputMarshalsAsInV17(t *testing.T) {
	for name, tc := range map[string]struct {
		data *mobiscroll.EventUpdateData
		want string
	}{
		"every 1.7 field set": {legacyUpdateData(), goldenUpdateFull},
		"required fields only": {&mobiscroll.EventUpdateData{
			Provider: mobiscroll.ProviderGoogle, CalendarID: "c", EventID: "e",
		}, goldenUpdateMin},
	} {
		t.Run(name, func(t *testing.T) {
			b, err := json.Marshal(tc.data)
			if err != nil {
				t.Fatalf("marshal: %v", err)
			}
			if string(b) != tc.want {
				t.Errorf("json.Marshal changed:\n got %s\nwant %s", b, tc.want)
			}

			c, srv := newWriteTestClient(t, `{"id":"e1","provider":"google","calendarId":"c1","title":"x"}`)
			if _, err := c.Events().Update(context.Background(), tc.data); err != nil {
				t.Fatalf("Update: %v", err)
			}
			if got := string(srv.Requests()[0].Body); got != tc.want {
				t.Errorf("request body changed:\n got %s\nwant %s", got, tc.want)
			}
		})
	}
}

func TestEventCreateData_ExistingInputMarshalsAsInV17(t *testing.T) {
	start := time.Date(2027, 3, 9, 10, 0, 0, 0, time.UTC)
	data := &mobiscroll.EventCreateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c1", Title: "T", Start: start, End: start.Add(time.Hour),
		Recurrence: &mobiscroll.RecurrenceRule{Frequency: "WEEKLY", ByDay: []string{"MO"}},
	}
	c, srv := newWriteTestClient(t, `{"id":"e1","provider":"google","calendarId":"c1","title":"T"}`)
	if _, err := c.Events().Create(context.Background(), data); err != nil {
		t.Fatalf("Create: %v", err)
	}
	if got := string(srv.Requests()[0].Body); got != goldenCreate {
		t.Errorf("request body changed:\n got %s\nwant %s", got, goldenCreate)
	}
	rule, _ := json.Marshal(&mobiscroll.RecurrenceRule{Frequency: "DAILY"})
	if string(rule) != `{"frequency":"DAILY"}` {
		t.Errorf("rule JSON changed: %s", rule)
	}
}

func TestEvents_UpdateSendsNoRecurrenceKeyWhenAbsent(t *testing.T) {
	c, srv := newWriteTestClient(t, `{"id":"e1","provider":"google","calendarId":"c1","title":"x"}`)
	if _, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c1", EventID: "e1", Title: "x",
	}); err != nil {
		t.Fatalf("Update: %v", err)
	}
	var sent map[string]json.RawMessage
	if err := json.Unmarshal(srv.Requests()[0].Body, &sent); err != nil {
		t.Fatalf("body is not JSON: %v", err)
	}
	if _, ok := sent["recurrence"]; ok {
		t.Errorf("recurrence must not be sent when absent: %s", srv.Requests()[0].Body)
	}
}

func TestErrorMapping_ValidationErrorWithoutCodeKeepsMessageAndDetails(t *testing.T) {
	srv := testsupport.NewMockServer(t)
	srv.Enqueue(testsupport.MockResponse{
		Status:  400,
		Body:    `{"message":"title is required","details":{"field":"title"}}`,
		Headers: map[string]string{"Content-Type": "application/json"},
	})
	c := mobiscroll.NewClient("id", "secret", "https://app/cb", mobiscroll.WithBaseURL(srv.URL+"/api"))
	c.SetCredentials(&mobiscroll.TokenResponse{AccessToken: "at"})

	_, err := c.Events().Create(context.Background(), &mobiscroll.EventCreateData{Provider: mobiscroll.ProviderGoogle, CalendarID: "c"})
	var ve *mobiscroll.ValidationError
	if !errors.As(err, &ve) {
		t.Fatalf("expected *ValidationError, got %T: %v", err, err)
	}
	if ve.Error() != "title is required" || ve.Code() != "VALIDATION_ERROR" || string(ve.Details) != `{"field":"title"}` {
		t.Errorf("unexpected error: %q %q %s", ve.Error(), ve.Code(), ve.Details)
	}
}

func TestCalendarEvent_ToleratesUnknownRecurrenceFields(t *testing.T) {
	var ev mobiscroll.CalendarEvent
	const payload = `{"provider":"google","id":"m","calendarId":"c","title":"T","recurrence":{"frequency":"DAILY","somethingNew":{"a":1}}}`
	if err := json.Unmarshal([]byte(payload), &ev); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if ev.ID != "m" {
		t.Errorf("unexpected event: %+v", ev)
	}
}

// IMP-13: Clear sends null for the named fields and nothing else changes.

func TestEventUpdateData_ClearSendsNullForTheNamedFields(t *testing.T) {
	data := &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderCalDav, CalendarID: "c", EventID: "e",
		Clear: []mobiscroll.EventField{
			mobiscroll.ClearTitle, mobiscroll.ClearDescription, mobiscroll.ClearLocation, mobiscroll.ClearAttendees,
			mobiscroll.ClearCustom, mobiscroll.ClearAvailability, mobiscroll.ClearPrivacy, mobiscroll.ClearStatus,
			mobiscroll.ClearConference,
		},
	}
	c, srv := newWriteTestClient(t, `{"id":"e","provider":"caldav","calendarId":"c","title":"x"}`)
	if _, err := c.Events().Update(context.Background(), data); err != nil {
		t.Fatalf("Update: %v", err)
	}
	const want = `{"provider":"caldav","calendarId":"c","eventId":"e","title":null,"description":null,"location":null,"attendees":null,"custom":null,"availability":null,"privacy":null,"status":null,"conference":null}`
	if got := string(srv.Requests()[0].Body); got != want {
		t.Errorf("body:\n got %s\nwant %s", got, want)
	}
}

func TestEventUpdateData_ClearKeepsTheOtherFieldsAndWinsOverASetValue(t *testing.T) {
	data := &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c", EventID: "e",
		Title: "kept", Description: "set and cleared", Custom: map[string]any{"k": "v"},
		Clear: []mobiscroll.EventField{mobiscroll.ClearDescription, mobiscroll.ClearCustom, mobiscroll.ClearDescription},
	}
	b, err := json.Marshal(data)
	if err != nil {
		t.Fatalf("marshal: %v", err)
	}
	const want = `{"provider":"google","calendarId":"c","eventId":"e","title":"kept","description":null,"custom":null}`
	if string(b) != want {
		t.Errorf("got %s\nwant %s", b, want)
	}
	if data.Description != "set and cleared" || data.Custom == nil {
		t.Error("marshalling changed the caller's struct")
	}
}

func TestEventUpdateData_ClearEmptyLeavesTheV17JSON(t *testing.T) {
	for name, clear := range map[string][]mobiscroll.EventField{"nil": nil, "empty": {}} {
		data := legacyUpdateData()
		data.Clear = clear
		b, err := json.Marshal(data)
		if err != nil {
			t.Fatalf("%s: marshal: %v", name, err)
		}
		if string(b) != goldenUpdateFull {
			t.Errorf("%s: JSON changed:\n got %s\nwant %s", name, b, goldenUpdateFull)
		}
	}
}

func TestEvents_UpdateRefusesAnUnknownClearNameBeforeSending(t *testing.T) {
	c, srv := newWriteTestClient(t, `{"id":"e"}`)
	_, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c", EventID: "e",
		Clear: []mobiscroll.EventField{mobiscroll.ClearTitle, "start"},
	})
	if err == nil || !strings.Contains(err.Error(), `"start"`) {
		t.Fatalf("want an error naming start, got %v", err)
	}
	if n := len(srv.Requests()); n != 0 {
		t.Errorf("a request was sent (%d)", n)
	}
	if _, err := json.Marshal(&mobiscroll.EventUpdateData{Clear: []mobiscroll.EventField{"nope"}}); err == nil {
		t.Error("json.Marshal accepted an unknown Clear name")
	}
}
