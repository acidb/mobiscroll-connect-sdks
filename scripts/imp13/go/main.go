// IMP-13 (1.8.0) live check for the Go SDK: EventUpdateData.Clear removes the value of a field.
//
// Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
//  1. Events().Create with title, description, location, custom, availability, privacy, status and conference set
//  2. Events().Update with only a new title            -> every other field keeps its value
//  3. Events().Update with Clear on the nine fields    -> the values are removed / reset (1.7.x could not send null)
//  4. Events().Delete, then a read that must not find the event
//
// Each step is read back with Events().List. The event is deleted even when a check fails.
//
// Usage (Go 1.22+, from scripts/imp13/go):
//
//	CONNECT_TOKEN=<token> go run . --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
//
// The token is read from the environment, never printed or written. Hosts other than localhost are refused.
// Not checked here: the provider's own app, attendees (none on the event).
package main

import (
	"context"
	"encoding/json"
	"flag"
	"fmt"
	"os"
	"regexp"
	"sort"
	"strings"
	"time"

	mobiscroll "github.com/acidb/mobiscroll-connect-sdks/sdks/go"
)

var fails int

func check(name string, got, want string) {
	ok := got == want
	if !ok {
		fails++
	}
	show := func(s string) string {
		if s == "" {
			return "-"
		}
		return s
	}
	status := "ok  "
	suffix := ""
	if !ok {
		status = "FAIL"
		suffix = fmt.Sprintf("   (expected %s)", show(want))
	}
	fmt.Printf("  %s %-14s %s%s\n", status, name, show(got), suffix)
}

func snap(e *mobiscroll.CalendarEvent) map[string]string {
	if e == nil {
		return nil
	}
	iso := func(t *time.Time) string {
		if t == nil {
			return ""
		}
		return t.UTC().Format(time.RFC3339)
	}
	custom := ""
	if len(e.Custom) > 0 {
		keys := make([]string, 0, len(e.Custom))
		for k := range e.Custom {
			keys = append(keys, k)
		}
		sort.Strings(keys)
		parts := make([]string, 0, len(keys))
		for _, k := range keys {
			v, _ := json.Marshal(e.Custom[k])
			parts = append(parts, fmt.Sprintf("%q:%s", k, v))
		}
		custom = "{" + strings.Join(parts, ",") + "}"
	}
	conference := e.Conference
	if conference == "" && e.ConferenceData != nil {
		if u, ok := e.ConferenceData["url"].(string); ok {
			conference = u
		}
	}
	return map[string]string{
		"title": e.Title, "description": e.Description, "location": e.Location,
		"start": iso(e.Start), "end": iso(e.End), "custom": custom,
		"availability": e.Availability, "privacy": e.Privacy, "status": e.Status, "conference": conference,
	}
}

func main() {
	calendar := flag.String("calendar", "", "CalDAV calendar id (required)")
	base := flag.String("base", "http://localhost:3000/api", "API base URL (localhost only)")
	provider := flag.String("provider", "caldav", "provider")
	flag.Parse()
	token := os.Getenv("CONNECT_TOKEN")
	if token == "" {
		die("Set CONNECT_TOKEN in the environment.")
	}
	if *calendar == "" {
		die("--calendar=<calendarId> is required.")
	}
	*base = strings.TrimRight(*base, "/")
	if !regexp.MustCompile(`^https?://(localhost|127\.0\.0\.1)(:\d+)?(/|$)`).MatchString(*base) {
		die(fmt.Sprintf("Refusing %s: only localhost.", *base))
	}

	ctx := context.Background()
	client := mobiscroll.NewClient("imp13", "imp13", "http://localhost/cb", mobiscroll.WithBaseURL(*base))
	client.SetCredentials(&mobiscroll.TokenResponse{AccessToken: token, TokenType: "Bearer", ExpiresIn: 3600})
	prov := mobiscroll.Provider(*provider)

	title := fmt.Sprintf("zz-sdk-go %s", fmt.Sprintf("%x", time.Now().UnixMilli()))
	winStart := time.Date(2027, 2, 20, 0, 0, 0, 0, time.UTC)
	winEnd := time.Date(2027, 5, 1, 0, 0, 0, 0, time.UTC)

	read := func(id string) (map[string]string, error) {
		r, err := client.Events().List(ctx, &mobiscroll.EventListParams{
			Start: &winStart, End: &winEnd, CalendarIDs: map[mobiscroll.Provider][]string{prov: {*calendar}},
			SingleEvents: mobiscroll.Ptr(false), PageSize: mobiscroll.Ptr(100),
		})
		if err != nil {
			return nil, err
		}
		for i := range r.Events {
			if r.Events[i].ID == id {
				return snap(&r.Events[i]), nil
			}
		}
		return nil, nil
	}

	var id string
	func() {
		created, err := client.Events().Create(ctx, &mobiscroll.EventCreateData{
			Provider: prov, CalendarID: *calendar, Title: title, Description: "zz description", Location: "zz location",
			Start: time.Date(2027, 3, 1, 10, 0, 0, 0, time.UTC), End: time.Date(2027, 3, 1, 11, 0, 0, 0, time.UTC),
			Custom: map[string]any{"k1": "one", "k2": "two"}, Availability: "free", Privacy: "private", Status: "tentative",
			Conference: "https://example.com/zz-conn-meeting",
		})
		if err != nil {
			fails++
			fmt.Fprintln(os.Stderr, "ERROR create:", err)
			return
		}
		id = created.ID
		before, err := read(id)
		if err != nil || before == nil {
			fails++
			fmt.Fprintln(os.Stderr, "ERROR read:", err)
			return
		}
		fmt.Println("created", id)

		fmt.Println("\nupdate with only a new title: every other field keeps its value")
		if _, err := client.Events().Update(ctx, &mobiscroll.EventUpdateData{Provider: prov, CalendarID: *calendar, EventID: id, Title: title + " renamed"}); err != nil {
			fails++
			fmt.Fprintln(os.Stderr, "ERROR update:", err)
			return
		}
		kept, _ := read(id)
		check("title", kept["title"], title+" renamed")
		for _, f := range []string{"description", "location", "start", "end", "custom", "availability", "privacy", "status", "conference"} {
			check(f, kept[f], before[f])
		}

		fmt.Println("\nupdate with Clear on title, description, location, attendees, custom, availability, privacy, status, conference")
		if _, err := client.Events().Update(ctx, &mobiscroll.EventUpdateData{
			Provider: prov, CalendarID: *calendar, EventID: id,
			Clear: []mobiscroll.EventField{
				mobiscroll.ClearTitle, mobiscroll.ClearDescription, mobiscroll.ClearLocation, mobiscroll.ClearAttendees,
				mobiscroll.ClearCustom, mobiscroll.ClearAvailability, mobiscroll.ClearPrivacy, mobiscroll.ClearStatus,
				mobiscroll.ClearConference,
			},
		}); err != nil {
			fails++
			fmt.Fprintln(os.Stderr, "ERROR clear:", err)
			return
		}
		after, _ := read(id)
		check("title", after["title"], "")
		check("description", after["description"], "")
		check("location", after["location"], "")
		check("custom", after["custom"], "")
		check("availability", after["availability"], "busy")
		check("privacy", after["privacy"], "public")
		check("status", after["status"], "confirmed")
		check("conference", after["conference"], "")
		check("start", after["start"], before["start"])
		check("end", after["end"], before["end"])
	}()

	if id != "" {
		if err := client.Events().Delete(ctx, &mobiscroll.EventDeleteParams{Provider: prov, CalendarID: *calendar, EventID: id}); err != nil {
			fails++
			fmt.Fprintln(os.Stderr, "cleanup failed:", err)
		}
		gone, err := read(id)
		state := "gone"
		if err != nil || gone != nil {
			state = "still there"
		}
		check("deleted", state, "gone")
	}

	if fails > 0 {
		fmt.Printf("\n%d FAIL\n", fails)
		os.Exit(1)
	}
	fmt.Println("\nall ok")
}

func die(msg string) {
	fmt.Fprintln(os.Stderr, msg)
	os.Exit(2)
}
