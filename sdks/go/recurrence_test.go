package mobiscroll_test

import (
	"context"
	"encoding/json"
	"errors"
	"reflect"
	"strings"
	"testing"
	"time"

	mobiscroll "github.com/acidb/mobiscroll-connect-sdks/sdks/go"
	"github.com/acidb/mobiscroll-connect-sdks/sdks/go/testsupport"
)

const seriesMasterJSON = `{"id":"series123","provider":"google","calendarId":"primary","title":"Review",` +
	`"start":"2027-03-09T10:00:00.000Z","end":"2027-03-09T11:00:00.000Z",` +
	`"recurrence":{"frequency":"MONTHLY","interval":1,"byDay":["MO","TU","WE","TH","FR"],"bySetPos":[-1],"weekStart":"MO",` +
	`"exceptions":["20270427T080000Z","20270528T080000Z"],"lossy":true}}`

func TestEvents_CreateSendsWeekStartBySetPosAndOrdinalByDay(t *testing.T) {
	c, srv := newWriteTestClient(t, seriesMasterJSON)
	start := time.Date(2027, 3, 9, 10, 0, 0, 0, time.UTC)

	ev, err := c.Events().Create(context.Background(), &mobiscroll.EventCreateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "primary", Title: "Review", Start: start, End: start.Add(time.Hour),
		Recurrence: &mobiscroll.RecurrenceRule{
			Frequency: "MONTHLY", ByDay: []string{"MO", "TU", "WE", "TH", "FR"}, BySetPos: []int{-1}, WeekStart: "SU",
		},
	})
	if err != nil {
		t.Fatalf("Create: %v", err)
	}
	const want = `{"provider":"google","calendarId":"primary","title":"Review","start":"2027-03-09T10:00:00Z","end":"2027-03-09T11:00:00Z",` +
		`"recurrence":{"frequency":"MONTHLY","byDay":["MO","TU","WE","TH","FR"],"bySetPos":[-1],"weekStart":"SU"}}`
	if got := string(srv.Requests()[0].Body); got != want {
		t.Errorf("body:\n got %s\nwant %s", got, want)
	}
	if ev.Recurrence == nil || len(ev.Recurrence.Exceptions) != 2 {
		t.Errorf("the created master must carry Recurrence: %+v", ev.Recurrence)
	}

	c, srv = newWriteTestClient(t, seriesMasterJSON)
	if _, err := c.Events().Create(context.Background(), &mobiscroll.EventCreateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "primary", Title: "Pay day", Start: start, End: start.Add(time.Hour),
		Recurrence: &mobiscroll.RecurrenceRule{Frequency: "MONTHLY", ByDay: []string{"2TU", "-1FR"}},
	}); err != nil {
		t.Fatalf("Create: %v", err)
	}
	if body := string(srv.Requests()[0].Body); !strings.Contains(body, `"byDay":["2TU","-1FR"]`) {
		t.Errorf("ordinal byDay not sent as given: %s", body)
	}
}

func TestEvents_ListReturnsRecurrenceOnMastersOnly(t *testing.T) {
	c, _ := newListTestClient(t, `{"events":[`+seriesMasterJSON+`,`+
		`{"id":"series123_20270309","provider":"google","calendarId":"primary","title":"Review","recurringEventId":"series123"},`+
		`{"id":"single","provider":"google","calendarId":"primary","title":"Once"},`+
		`{"id":"fast","provider":"microsoft","calendarId":"cal","title":"Every 30 min","recurrence":{"exceptions":[],"lossy":true}},`+
		`{"id":"cal1","provider":"apple","calendarId":"cal","title":"Daily","recurrence":{"frequency":"DAILY","count":3,"until":"20271231T000000Z"}}`+
		`]}`)
	resp, err := c.Events().List(context.Background(), &mobiscroll.EventListParams{SingleEvents: mobiscroll.Ptr(false)})
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	if len(resp.Events) != 5 {
		t.Fatalf("expected 5 events, got %d", len(resp.Events))
	}

	want := &mobiscroll.EventRecurrence{
		Frequency: "MONTHLY", Interval: mobiscroll.Ptr(1), ByDay: []string{"MO", "TU", "WE", "TH", "FR"},
		BySetPos: []int{-1}, WeekStart: "MO", Exceptions: []string{"20270427T080000Z", "20270528T080000Z"}, Lossy: true,
	}
	if got := resp.Events[0].Recurrence; !reflect.DeepEqual(got, want) {
		t.Errorf("master Recurrence = %+v, want %+v", got, want)
	}
	if resp.Events[1].Recurrence != nil || resp.Events[1].RecurringEventID != "series123" {
		t.Errorf("an occurrence has no Recurrence: %+v", resp.Events[1])
	}
	if resp.Events[2].Recurrence != nil {
		t.Errorf("a single event has no Recurrence: %+v", resp.Events[2].Recurrence)
	}
	fast := resp.Events[3].Recurrence
	if fast == nil || fast.Frequency != "" || !fast.Lossy || len(fast.Exceptions) != 0 {
		t.Errorf("a sub-daily rule has an empty Frequency and Lossy true: %+v", fast)
	}
	if daily := resp.Events[4].Recurrence; daily == nil || daily.Count == nil || *daily.Count != 3 || daily.Until != "20271231T000000Z" || daily.Lossy {
		t.Errorf("unexpected daily Recurrence: %+v", daily)
	}
}

func decodeBody(t *testing.T, body []byte) map[string]json.RawMessage {
	t.Helper()
	var sent map[string]json.RawMessage
	if err := json.Unmarshal(body, &sent); err != nil {
		t.Fatalf("body is not JSON: %v: %s", err, body)
	}
	return sent
}

func TestEvents_UpdateRemoveRecurrenceSendsNull(t *testing.T) {
	c, srv := newWriteTestClient(t, `{"id":"series123","provider":"google","calendarId":"primary","title":"Review"}`)
	ev, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "primary", EventID: "series123", Title: "Review",
		RemoveRecurrence: true,
	})
	if err != nil {
		t.Fatalf("Update: %v", err)
	}
	if ev.Recurrence != nil {
		t.Errorf("a series turned single has no Recurrence: %+v", ev.Recurrence)
	}
	req := srv.Requests()[0]
	if req.Method != "PUT" || req.Path != "/api/event" {
		t.Fatalf("unexpected request: %s %s", req.Method, req.Path)
	}
	const want = `{"provider":"google","calendarId":"primary","eventId":"series123","title":"Review","recurrence":null}`
	if got := string(req.Body); got != want {
		t.Errorf("body:\n got %s\nwant %s", got, want)
	}
	if got := strings.Count(string(req.Body), `"recurrence"`); got != 1 {
		t.Errorf("recurrence must appear exactly once, found %d: %s", got, req.Body)
	}
}

func TestEvents_UpdateRemoveRecurrenceKeepsEveryOtherField(t *testing.T) {
	c, srv := newWriteTestClient(t, `{"id":"series123","provider":"google","calendarId":"c1","title":"x"}`)
	data := legacyUpdateData()
	data.Recurrence = nil
	data.RemoveRecurrence = true
	if _, err := c.Events().Update(context.Background(), data); err != nil {
		t.Fatalf("Update: %v", err)
	}
	var want map[string]json.RawMessage
	if err := json.Unmarshal([]byte(goldenUpdateFull), &want); err != nil {
		t.Fatal(err)
	}
	want["recurrence"] = json.RawMessage("null")
	got := decodeBody(t, srv.Requests()[0].Body)
	if !reflect.DeepEqual(got, want) {
		t.Errorf("body:\n got %s\nwant the 1.7 body with recurrence null", srv.Requests()[0].Body)
	}
}

func TestEvents_UpdateRemoveRecurrenceIsRetriedAfterARefresh(t *testing.T) {
	srv := testsupport.NewMockServer(t)
	srv.Enqueue(testsupport.MockResponse{Status: 401, Body: `{"message":"expired"}`, Headers: map[string]string{"Content-Type": "application/json"}})
	srv.EnqueueJSON(`{"access_token":"new","refresh_token":"rt2"}`)
	srv.EnqueueJSON(`{"id":"series123","provider":"google","calendarId":"c1","title":"x"}`)
	c := mobiscroll.NewClient("id", "secret", "https://app/cb", mobiscroll.WithBaseURL(srv.URL+"/api"))
	c.SetCredentials(&mobiscroll.TokenResponse{AccessToken: "at", RefreshToken: "rt"})

	if _, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c1", EventID: "series123", RemoveRecurrence: true,
	}); err != nil {
		t.Fatalf("Update: %v", err)
	}
	reqs := srv.Requests()
	if len(reqs) != 3 {
		t.Fatalf("expected 3 requests, got %d", len(reqs))
	}
	for _, i := range []int{0, 2} {
		if got := decodeBody(t, reqs[i].Body)["recurrence"]; string(got) != "null" {
			t.Errorf("request %d recurrence = %s, want null", i, got)
		}
	}
}

func TestEvents_UpdateRemoveRecurrenceWithRecurrenceIsAValidationError(t *testing.T) {
	c, srv := newWriteTestClient(t)
	_, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "c1", EventID: "e1",
		Recurrence:       &mobiscroll.RecurrenceRule{Frequency: "DAILY"},
		RemoveRecurrence: true,
	})
	var ve *mobiscroll.ValidationError
	if !errors.As(err, &ve) {
		t.Fatalf("expected *ValidationError, got %T: %v", err, err)
	}
	if ve.Code() != "VALIDATION_ERROR" || ve.Reason != "" {
		t.Errorf("unexpected error: %+v", ve)
	}
	if n := srv.RequestCount(); n != 0 {
		t.Errorf("no request may be sent, got %d", n)
	}
}

func TestEvents_UpdateReplacesTheRuleWhenRecurrenceIsSet(t *testing.T) {
	c, srv := newWriteTestClient(t, seriesMasterJSON)
	if _, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "primary", EventID: "series123",
		Recurrence: &mobiscroll.RecurrenceRule{Frequency: "WEEKLY", WeekStart: "SU", BySetPos: []int{1}},
	}); err != nil {
		t.Fatalf("Update: %v", err)
	}
	const want = `{"provider":"google","calendarId":"primary","eventId":"series123","recurrence":{"frequency":"WEEKLY","bySetPos":[1],"weekStart":"SU"}}`
	if got := string(srv.Requests()[0].Body); got != want {
		t.Errorf("body:\n got %s\nwant %s", got, want)
	}
}

func TestEventRecurrence_RuleSendsTheRuleBackWithoutExceptionsOrLossy(t *testing.T) {
	c, _ := newListTestClient(t, `{"events":[`+seriesMasterJSON+`]}`)
	resp, err := c.Events().List(context.Background(), &mobiscroll.EventListParams{SingleEvents: mobiscroll.Ptr(false)})
	if err != nil {
		t.Fatalf("List: %v", err)
	}
	master := resp.Events[0]

	c2, srv := newWriteTestClient(t, seriesMasterJSON)
	if _, err := c2.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: master.Provider, CalendarID: master.CalendarID, EventID: master.ID, Recurrence: master.Recurrence.Rule(),
	}); err != nil {
		t.Fatalf("Update: %v", err)
	}
	const want = `{"provider":"google","calendarId":"primary","eventId":"series123","recurrence":` +
		`{"frequency":"MONTHLY","interval":1,"byDay":["MO","TU","WE","TH","FR"],"bySetPos":[-1],"weekStart":"MO"}}`
	if got := string(srv.Requests()[0].Body); got != want {
		t.Errorf("body:\n got %s\nwant %s", got, want)
	}
}

func TestEventRecurrence_Rule(t *testing.T) {
	var nilRecurrence *mobiscroll.EventRecurrence
	if nilRecurrence.Rule() != nil {
		t.Error("Rule of a nil EventRecurrence must be nil")
	}
	var ev mobiscroll.CalendarEvent
	if ev.Recurrence.Rule() != nil {
		t.Error("Rule of an event without Recurrence must be nil")
	}

	r := &mobiscroll.EventRecurrence{
		Frequency: "YEARLY", Interval: mobiscroll.Ptr(2), Count: mobiscroll.Ptr(4), Until: "20301231",
		ByDay: []string{"-1FR"}, ByMonthDay: []int{1}, ByMonth: []int{3}, BySetPos: []int{1}, WeekStart: "SU",
		Exceptions: []string{"20270427T080000Z"}, Lossy: true,
	}
	want := &mobiscroll.RecurrenceRule{
		Frequency: "YEARLY", Interval: mobiscroll.Ptr(2), Count: mobiscroll.Ptr(4), Until: "20301231",
		ByDay: []string{"-1FR"}, ByMonthDay: []int{1}, ByMonth: []int{3}, BySetPos: []int{1}, WeekStart: "SU",
	}
	got := r.Rule()
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("Rule() = %+v, want %+v", got, want)
	}
	// The rule shares no memory with the recurrence.
	got.ByDay[0] = "MO"
	*got.Interval = 9
	if r.ByDay[0] != "-1FR" || *r.Interval != 2 {
		t.Errorf("changing the rule changed the recurrence: %+v", r)
	}
	if empty := (&mobiscroll.EventRecurrence{Frequency: "DAILY"}).Rule(); empty.ByDay != nil || empty.BySetPos != nil || empty.Interval != nil {
		t.Errorf("absent fields stay absent: %+v", empty)
	}
}

func TestEvents_UpdateFollowingReturnsTheNewSeries(t *testing.T) {
	c, srv := newWriteTestClient(t, `{"id":"newSeries456","provider":"google","calendarId":"primary","title":"Review",`+
		`"recurrence":{"frequency":"WEEKLY","exceptions":[],"lossy":false}}`)
	ev, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
		Provider: mobiscroll.ProviderGoogle, CalendarID: "primary", EventID: "occurrence789", RecurringEventID: "series123",
		UpdateMode: "following", Location: "Room B",
	})
	if err != nil {
		t.Fatalf("Update: %v", err)
	}
	if ev.ID != "newSeries456" || ev.Recurrence == nil || ev.Recurrence.Frequency != "WEEKLY" {
		t.Errorf("expected the new series: %+v", ev)
	}
	body := string(srv.Requests()[0].Body)
	for _, want := range []string{`"eventId":"occurrence789"`, `"recurringEventId":"series123"`, `"updateMode":"following"`} {
		if !strings.Contains(body, want) {
			t.Errorf("body missing %q: %s", want, body)
		}
	}
}

func TestErrorMapping_ValidationErrorReason(t *testing.T) {
	for _, tc := range []struct {
		name   string
		status int
		body   string
		reason string
	}{
		{"recurrence_invalid", 400, `{"message":"bad rule","code":"recurrence_invalid"}`, "recurrence_invalid"},
		{"recurrence_unsupported", 400, `{"message":"cannot store","code":"recurrence_unsupported"}`, "recurrence_unsupported"},
		{"422 with a code", 422, `{"message":"bad rule","code":"recurrence_invalid"}`, "recurrence_invalid"},
		{"no code", 400, `{"message":"bad rule"}`, ""},
		{"empty code", 400, `{"message":"bad rule","code":""}`, ""},
		{"numeric code", 400, `{"message":"bad rule","code":42}`, ""},
		{"null code", 400, `{"message":"bad rule","code":null}`, ""},
		{"object code", 400, `{"message":"bad rule","code":{"x":1}}`, ""},
		{"body is not JSON", 400, `Bad Request`, ""},
		{"empty body", 400, ``, ""},
	} {
		t.Run(tc.name, func(t *testing.T) {
			srv := testsupport.NewMockServer(t)
			srv.Enqueue(testsupport.MockResponse{Status: tc.status, Body: tc.body, Headers: map[string]string{"Content-Type": "application/json"}})
			c := mobiscroll.NewClient("id", "secret", "https://app/cb", mobiscroll.WithBaseURL(srv.URL+"/api"))
			c.SetCredentials(&mobiscroll.TokenResponse{AccessToken: "at"})

			_, err := c.Events().Update(context.Background(), &mobiscroll.EventUpdateData{
				Provider: mobiscroll.ProviderGoogle, CalendarID: "c", EventID: "e",
				Recurrence: &mobiscroll.RecurrenceRule{Frequency: "DAILY"},
			})
			var ve *mobiscroll.ValidationError
			if !errors.As(err, &ve) {
				t.Fatalf("expected *ValidationError, got %T: %v", err, err)
			}
			if ve.Reason != tc.reason {
				t.Errorf("Reason = %q, want %q", ve.Reason, tc.reason)
			}
			if ve.Code() != "VALIDATION_ERROR" {
				t.Errorf("Code() = %q, must stay VALIDATION_ERROR", ve.Code())
			}
			if tc.name == "recurrence_invalid" && ve.Error() != "bad rule" {
				t.Errorf("Error() = %q, must stay the message", ve.Error())
			}
		})
	}
}

func TestVerifyWebhook_SeriesMasterHasRecurrenceAndADeletedMasterHasNone(t *testing.T) {
	master, err := verifySignedEvent(t,
		`{"provider":"google","id":"series123","calendarId":"cal","title":"Review","changeType":"updated",`+
			`"start":"2027-03-09T10:00:00.000Z","end":"2027-03-09T11:00:00.000Z",`+
			`"recurrence":{"frequency":"WEEKLY","byDay":["TU"],"weekStart":"MO","exceptions":["20270316T100000Z"],"lossy":false}}`,
		"google")
	if err != nil {
		t.Fatalf("VerifyWebhook: %v", err)
	}
	want := &mobiscroll.EventRecurrence{Frequency: "WEEKLY", ByDay: []string{"TU"}, WeekStart: "MO", Exceptions: []string{"20270316T100000Z"}}
	if !reflect.DeepEqual(master.Recurrence, want) {
		t.Errorf("master Recurrence = %+v, want %+v", master.Recurrence, want)
	}

	deleted, err := verifySignedEvent(t, `{"provider":"google","id":"series123","calendarId":"cal","changeType":"deleted"}`, "google")
	if err != nil {
		t.Fatalf("VerifyWebhook: %v", err)
	}
	if deleted.Recurrence != nil || deleted.ChangeType != "deleted" {
		t.Errorf("a deleted master has no Recurrence: %+v", deleted)
	}

	// A master with a conference object still converts the conference and keeps Recurrence.
	withConference, err := verifySignedEvent(t,
		conferenceEventJSON("google", `"conference":{"url":"https://meet.example/x","provider":"google"},`+
			`"recurrence":{"frequency":"DAILY","exceptions":[],"lossy":false}`), "google")
	if err != nil {
		t.Fatalf("VerifyWebhook: %v", err)
	}
	if withConference.Conference != "https://meet.example/x" || withConference.Recurrence == nil || withConference.Recurrence.Frequency != "DAILY" {
		t.Errorf("unexpected event: %+v", withConference)
	}
}
