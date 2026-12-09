package com.mobiscroll.connect.sample;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mobiscroll.connect.MobiscrollConnectClient;
import com.mobiscroll.connect.exceptions.AuthenticationException;
import com.mobiscroll.connect.exceptions.CalendarPermissionException;
import com.mobiscroll.connect.exceptions.MobiscrollConnectException;
import com.mobiscroll.connect.exceptions.NetworkException;
import com.mobiscroll.connect.exceptions.NotFoundException;
import com.mobiscroll.connect.exceptions.RateLimitException;
import com.mobiscroll.connect.exceptions.ServerException;
import com.mobiscroll.connect.exceptions.ValidationException;
import com.mobiscroll.connect.models.AuthUrlParams;
import com.mobiscroll.connect.models.Attendee;
import com.mobiscroll.connect.models.Calendar;
import com.mobiscroll.connect.models.CalendarEvent;
import com.mobiscroll.connect.models.EventCreateData;
import com.mobiscroll.connect.models.EventDeleteParams;
import com.mobiscroll.connect.models.EventListParams;
import com.mobiscroll.connect.models.EventRecurrence;
import com.mobiscroll.connect.models.EventUpdateData;
import com.mobiscroll.connect.models.EventsListResponse;
import com.mobiscroll.connect.models.RecurrenceRule;
import com.mobiscroll.connect.models.TokenResponse;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.view.RedirectView;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
public class ConnectController {

    private static final ObjectMapper JSON = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(SerializationFeature.INDENT_OUTPUT);

    private final MobiscrollConnectClient client;

    public ConnectController(MobiscrollConnectClient client) {
        this.client = client;
    }

    // ── Token helpers (httpOnly cookies) ───────────────────────────────────────

    private static TokenResponse readTokens(HttpServletRequest req) {
        if (req.getCookies() == null) return null;
        String at = null, rt = null;
        for (Cookie c : req.getCookies()) {
            if ("access_token".equals(c.getName()))  at = c.getValue();
            if ("refresh_token".equals(c.getName())) rt = c.getValue();
        }
        if ((at == null || at.isEmpty()) && (rt == null || rt.isEmpty())) return null;
        return new TokenResponse(at != null ? at : "", "Bearer", null, rt, null);
    }

    private static void writeTokens(HttpServletResponse res, TokenResponse tokens) {
        if (tokens.getAccessToken() != null && !tokens.getAccessToken().isEmpty()) {
            Cookie at = new Cookie("access_token", tokens.getAccessToken());
            at.setHttpOnly(true); at.setPath("/"); at.setMaxAge(7 * 24 * 3600);
            res.addCookie(at);
        }
        if (tokens.getRefreshToken() != null && !tokens.getRefreshToken().isEmpty()) {
            Cookie rt = new Cookie("refresh_token", tokens.getRefreshToken());
            rt.setHttpOnly(true); rt.setPath("/"); rt.setMaxAge(30 * 24 * 3600);
            res.addCookie(rt);
        }
    }

    private static void clearTokens(HttpServletResponse res) {
        Cookie at = new Cookie("access_token", "");
        at.setHttpOnly(true); at.setPath("/"); at.setMaxAge(0);
        res.addCookie(at);
        Cookie rt = new Cookie("refresh_token", "");
        rt.setHttpOnly(true); rt.setPath("/"); rt.setMaxAge(0);
        res.addCookie(rt);
    }

    private void bind(TokenResponse tokens, HttpServletResponse res) {
        client.setCredentials(tokens);
        client.onTokensRefreshed(t -> writeTokens(res, t));
    }

    private static String h(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String enc(String s) {
        return URLEncoder.encode(s != null ? s : "", StandardCharsets.UTF_8);
    }

    private static String layout(String title, String activePage, String body, boolean loggedIn) {
        return "<!doctype html>\n<html lang=\"en\">\n<head>\n"
                + "  <meta charset=\"utf-8\">\n"
                + "  <meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n"
                + "  <title>" + h(title) + " — Mobiscroll Connect Java</title>\n"
                + "  <link rel=\"stylesheet\" href=\"/app.css\">\n"
                + "</head>\n<body>\n"
                + "  <header class=\"nav-header\">\n"
                + "    <h2>Mobiscroll Connect — Java SDK demo</h2>\n"
                + "    <nav class=\"nav-menu\">\n"
                + "      <a href=\"/\" class=\"" + ("home".equals(activePage) ? "active" : "") + "\">Home</a>\n"
                + "      <a href=\"/calendars\" class=\"" + ("calendars".equals(activePage) ? "active" : "") + "\">Calendars</a>\n"
                + "      <a href=\"/events\" class=\"" + ("events".equals(activePage) ? "active" : "") + "\">Events</a>\n"
                + "      <a href=\"/event-edit\" class=\"" + ("event-edit".equals(activePage) ? "active" : "") + "\">Event Edit</a>\n"
                + (loggedIn ? "      <a href=\"/logout\" style=\"background:#dc3545\">Logout</a>\n" : "")
                + "    </nav>\n"
                + "  </header>\n"
                + "  <main class=\"page\">\n"
                + body + "\n"
                + "  </main>\n"
                + "</body>\n</html>";
    }

    // ── HOME ────────────────────────────────────────────────────────────────────

    @GetMapping(value = "/", produces = "text/html")
    public String home(HttpServletRequest req) {
        TokenResponse tokens = readTokens(req);
        String authUrl = client.auth().generateAuthUrl(AuthUrlParams.builder()
                .userId("demo-user")
                .lng(req.getParameter("lng")) // optional: try /?lng=es — languages: https://mobiscroll.com/docs/connect/localization#supported-languages
                .providers(Arrays.asList(
                        com.mobiscroll.connect.Provider.GOOGLE,
                        com.mobiscroll.connect.Provider.MICROSOFT,
                        com.mobiscroll.connect.Provider.APPLE,
                        com.mobiscroll.connect.Provider.CALDAV))
                .build());

        String body;
        if (tokens == null) {
            body = "<div class=\"alert alert-info\">"
                    + "<strong>Not connected.</strong> Connect a calendar account to get started."
                    + "</div>\n"
                    + "<a href=\"" + h(authUrl) + "\" class=\"btn btn-primary\">Connect calendar account</a>";
        } else {
            body = "<div class=\"alert alert-success\">"
                    + "<strong>Connected!</strong> You have an active session."
                    + "</div>\n"
                    + "<p style=\"margin-bottom:1.5rem\">"
                    + "<a href=\"/calendars\" class=\"btn btn-primary\" style=\"margin-right:.5rem\">View Calendars</a>"
                    + "<a href=\"/events\" class=\"btn btn-primary\" style=\"margin-right:.5rem\">View Events</a>"
                    + "<a href=\"/event-edit\" class=\"btn btn-primary\">Create / Edit Event</a>"
                    + "</p>"
                    + "<hr style=\"margin:1.5rem 0;border:none;border-top:1px solid #e5e7eb\">\n"
                    + "<p style=\"margin-bottom:.75rem;color:#374151;font-weight:500\">Connect another calendar account:</p>\n"
                    + "<a href=\"" + h(authUrl) + "\" class=\"btn btn-primary\">Connect calendar account</a>";
        }
        return layout("Home", "home", body, tokens != null);
    }

    // ── CALLBACK ────────────────────────────────────────────────────────────────

    @GetMapping("/oauth/callback")
    public Object callback(
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String error,
            HttpServletResponse res) {
        if (error != null && !error.isEmpty()) {
            return ResponseEntity.ok()
                    .contentType(org.springframework.http.MediaType.TEXT_HTML)
                    .body(layout("Error", "", "<div class=\"alert alert-error\">OAuth error: " + h(error) + "</div>", false));
        }
        if (code == null || code.isEmpty()) {
            return ResponseEntity.badRequest().body("Missing ?code");
        }
        TokenResponse tokens = client.auth().getToken(code);
        writeTokens(res, tokens);
        RedirectView rv = new RedirectView("/calendars");
        rv.setStatusCode(org.springframework.http.HttpStatus.FOUND);
        return rv;
    }

    // ── LOGOUT ──────────────────────────────────────────────────────────────────

    @GetMapping("/logout")
    public RedirectView logout(HttpServletResponse res) {
        clearTokens(res);
        return new RedirectView("/");
    }

    // ── CALENDARS PAGE ──────────────────────────────────────────────────────────

    @GetMapping(value = "/calendars", produces = "text/html")
    public Object calendars(HttpServletRequest req, HttpServletResponse res) {
        TokenResponse tokens = readTokens(req);
        if (tokens == null) {
            RedirectView rv = new RedirectView("/");
            rv.setStatusCode(org.springframework.http.HttpStatus.FOUND);
            return rv;
        }
        bind(tokens, res);

        List<Calendar> calendars = null;
        String errorMsg = null;
        try {
            calendars = client.calendars().list();
        } catch (Exception ex) {
            errorMsg = ex.getMessage();
        }

        StringBuilder rows = new StringBuilder();
        if (calendars != null && !calendars.isEmpty()) {
            for (Calendar c : calendars) {
                String prov = c.getProvider() != null ? c.getProvider().toString().toLowerCase() : "";
                rows.append("<tr>")
                    .append("<td><span class=\"provider-badge provider-").append(h(prov)).append("\">").append(h(prov)).append("</span></td>")
                    .append("<td class=\"event-title\">").append(h(calendarDisplayName(c))).append("</td>")
                    .append("<td><code style=\"font-size:.75rem\">").append(h(c.getId())).append("</code></td>")
                    .append("<td>").append(h(c.getTimeZone())).append("</td>")
                    .append("<td><a href=\"/event-edit?calendarId=").append(enc(c.getId())).append("&amp;provider=").append(enc(prov)).append("\">create event</a></td>")
                    .append("</tr>\n");
            }
        } else {
            rows.append("<tr><td colspan=\"5\" style=\"text-align:center;color:#6b7280;padding:2rem\">No calendars found.</td></tr>");
        }

        String body = "<h1>Calendars</h1>\n"
                + (errorMsg != null ? "<div class=\"alert alert-error\">" + h(errorMsg) + "</div>\n" : "")
                + "<div class=\"events-table-wrap\">\n"
                + "  <table>\n"
                + "    <thead><tr><th>Provider</th><th>Title</th><th>ID</th><th>Timezone</th><th></th></tr></thead>\n"
                + "    <tbody>" + rows + "</tbody>\n"
                + "  </table>\n"
                + "</div>";

        return layout("Calendars", "calendars", body, true);
    }

    // ── EVENTS PAGE ─────────────────────────────────────────────────────────────

    @GetMapping(value = "/events", produces = "text/html")
    public Object events(
            HttpServletRequest req, HttpServletResponse res,
            @RequestParam(required = false) String start,
            @RequestParam(required = false) String end,
            @RequestParam(required = false, defaultValue = "100") int pageSize,
            @RequestParam(required = false, defaultValue = "true") boolean singleEvents,
            @RequestParam(required = false) String nextPageToken) {

        TokenResponse tokens = readTokens(req);
        if (tokens == null) {
            RedirectView rv = new RedirectView("/");
            rv.setStatusCode(org.springframework.http.HttpStatus.FOUND);
            return rv;
        }
        bind(tokens, res);

        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        OffsetDateTime startDt = parseOrDefault(start, now.minusDays(31));
        OffsetDateTime endDt   = parseOrDefault(end,   now.plusDays(90));
        int ps = Math.max(1, Math.min(1000, pageSize));

        EventsListResponse result = null;
        String errorMsg = null;
        try {
            result = client.events().list(EventListParams.builder()
                    .start(startDt).end(endDt)
                    .pageSize(ps)
                    .singleEvents(singleEvents)
                    .nextPageToken(nextPageToken)
                    .build());
        } catch (Exception ex) {
            errorMsg = ex.getMessage();
        }

        String startVal = startDt.toString().substring(0, 16);
        String endVal   = endDt.toString().substring(0, 16);

        StringBuilder rows = new StringBuilder();
        if (result != null && result.getEvents() != null && !result.getEvents().isEmpty()) {
            for (CalendarEvent e : result.getEvents()) {
                String prov = e.getProvider() != null ? e.getProvider().toString().toLowerCase() : "";
                String startStr = e.getStart() != null ? e.getStart().toString().replace("T", " ").substring(0, 16) : "";
                String endStr   = e.getEnd()   != null ? e.getEnd().toString().substring(11, 16) : "";
                rows.append("<tr>")
                    .append("<td><span class=\"provider-badge provider-").append(h(prov)).append("\">").append(h(prov)).append("</span></td>")
                    .append("<td><div class=\"event-title\">").append(h(e.getTitle())).append("</div>")
                    .append("<div class=\"event-meta\">").append(h(e.getCalendarId())).append("</div></td>")
                    .append("<td>").append(h(startStr)).append("<br><span class=\"event-meta\">→ ").append(h(endStr)).append("</span></td>")
                    .append("<td>").append(Boolean.TRUE.equals(e.getAllDay()) ? "<span style='color:#6b7280;font-size:.8rem'>all day</span>" : "").append("</td>")
                    .append("<td><a href=\"/event-edit?eventId=").append(enc(e.getId()))
                    .append("&amp;calendarId=").append(enc(e.getCalendarId()))
                    .append("&amp;provider=").append(enc(prov));
                // An occurrence also passes its series and its start, so the edit page can find it again.
                if (e.getRecurringEventId() != null && !e.getRecurringEventId().isEmpty()) {
                    rows.append("&amp;recurringEventId=").append(enc(e.getRecurringEventId()));
                    if (e.getStart() != null) rows.append("&amp;start=").append(enc(e.getStart().toString()));
                }
                rows.append("\">edit</a></td>")
                    .append("</tr>\n");
            }
        } else {
            rows.append("<tr><td colspan=\"5\" style=\"text-align:center;color:#6b7280;padding:2rem\">No events found for this range.</td></tr>");
        }

        String nextPageQs = (result != null && result.getNextPageToken() != null && !result.getNextPageToken().isEmpty())
                ? "start=" + enc(startVal) + "&end=" + enc(endVal) + "&pageSize=" + ps + "&singleEvents=" + singleEvents + "&nextPageToken=" + enc(result.getNextPageToken())
                : null;

        String eventsJson = "";
        if (result != null) {
            try { eventsJson = JSON.writeValueAsString(result); } catch (Exception ignored) {}
        }

        String body = "<h1>Events</h1>\n"

                + "<div class=\"filter-form\">\n"
                + "  <form method=\"get\" action=\"/events\">\n"
                + "    <div class=\"filter-row\">\n"
                + "      <div class=\"filter-group\"><label for=\"start\">Start date</label>"
                + "<input type=\"datetime-local\" id=\"start\" name=\"start\" value=\"" + h(startVal) + "\"></div>\n"
                + "      <div class=\"filter-group\"><label for=\"end\">End date</label>"
                + "<input type=\"datetime-local\" id=\"end\" name=\"end\" value=\"" + h(endVal) + "\"></div>\n"
                + "      <div class=\"filter-group\"><label for=\"pageSize\">Page size</label>"
                + "<input type=\"number\" id=\"pageSize\" name=\"pageSize\" min=\"1\" max=\"1000\" value=\"" + ps + "\"></div>\n"
                + "      <button type=\"submit\" class=\"btn btn-primary\">Load</button>\n"
                + "    </div>\n"
                + "    <div class=\"checkbox-group\">\n"
                + "      <input type=\"checkbox\" id=\"singleEvents\" name=\"singleEvents\" value=\"true\" " + (singleEvents ? "checked" : "") + ">\n"
                + "      <label for=\"singleEvents\">Single Events (expand recurring)</label>\n"
                + "    </div>\n"
                + "  </form>\n"
                + "</div>\n"

                + "<div class=\"api-info\">"
                + "<span class=\"api-badge\">GET</span>"
                + "<span class=\"api-url\">/events?start=" + h(startVal) + "&amp;end=" + h(endVal) + "&amp;pageSize=" + ps + "&amp;singleEvents=" + singleEvents
                + (nextPageToken != null ? "&amp;nextPageToken=…" : "") + "</span>"
                + "</div>\n"

                + (errorMsg != null ? "<div class=\"alert alert-error\">" + h(errorMsg) + "</div>\n" : "")

                + "<div class=\"events-table-wrap\">\n"
                + "  <table>\n"
                + "    <thead><tr><th>Provider</th><th>Title / Calendar</th><th>Start → End</th><th></th><th></th></tr></thead>\n"
                + "    <tbody>" + rows + "</tbody>\n"
                + "  </table>\n"
                + "</div>\n"

                + (result != null && result.getEvents() != null && !result.getEvents().isEmpty()
                ? "<details style=\"margin-top:1.5rem\">"
                + "<summary style=\"cursor:pointer;font-weight:600;color:#374151\">Raw API response JSON</summary>"
                + "<pre class=\"result-box\">" + h(eventsJson) + "</pre>"
                + "</details>\n" : "")

                + (nextPageQs != null
                ? "<div class=\"pagination-bar\"><a href=\"/events?" + h(nextPageQs) + "\" class=\"btn btn-primary\">Load next page →</a></div>\n"
                : "");

        return layout("Events", "events", body, true);
    }

    // ── EVENT EDIT PAGE ─────────────────────────────────────────────────────────

    @GetMapping(value = "/event-edit", produces = "text/html")
    public Object eventEdit(
            HttpServletRequest req, HttpServletResponse res,
            @RequestParam(required = false) String eventId,
            @RequestParam(required = false) String calendarId,
            @RequestParam(required = false) String provider,
            // The series of an occurrence, and the start of the occurrence the events list passed.
            @RequestParam(required = false) String recurringEventId,
            @RequestParam(required = false) String start) {

        TokenResponse tokens = readTokens(req);
        if (tokens == null) {
            RedirectView rv = new RedirectView("/");
            rv.setStatusCode(org.springframework.http.HttpStatus.FOUND);
            return rv;
        }
        bind(tokens, res);

        List<Calendar> calendars = List.of();
        try { calendars = client.calendars().list(); } catch (Exception ignored) {}

        // The event being edited, if one was asked for and can be read; else the form keeps its defaults.
        EditState st = loadEventForEdit(provider, calendarId, eventId, recurringEventId, start);
        CalendarEvent evt = st.event;

        OffsetDateTime now = OffsetDateTime.now(java.time.ZoneOffset.UTC);
        String defaultStart = editTime(evt != null ? evt.getStart() : null, now.toString().substring(0, 16));
        String defaultEnd   = editTime(evt != null ? evt.getEnd() : null, now.plusHours(1).toString().substring(0, 16));
        String attendeeLines = "";
        if (evt != null && evt.getAttendees() != null) {
            attendeeLines = evt.getAttendees().stream()
                    .map(Attendee::getEmail).filter(m -> m != null && !m.isEmpty())
                    .collect(Collectors.joining("\n"));
        }

        // Render all calendars; JS filters by provider on load and on change.
        StringBuilder calOptions = new StringBuilder();
        for (Calendar c : calendars) {
            String cp = c.getProvider() != null ? c.getProvider().toString().toLowerCase() : "";
            calOptions.append("<option value=\"").append(h(c.getId())).append("\"")
                    .append(c.getId() != null && c.getId().equals(calendarId) ? " selected" : "").append(">")
                    .append(h(calendarDisplayName(c))).append(" (").append(h(cp)).append(")</option>\n");
        }

        String calJson;
        try {
            List<Map<String, String>> calList = new java.util.ArrayList<>();
            for (Calendar c : calendars) {
                String cp = c.getProvider() != null ? c.getProvider().toString().toLowerCase() : "";
                calList.add(Map.of("id", c.getId() != null ? c.getId() : "", "title", calendarDisplayName(c), "provider", cp));
            }
            calJson = JSON.writeValueAsString(calList);
        } catch (Exception e) {
            calJson = "[]";
        }

        String body = "<h1>Create / Edit Event</h1>\n"
                + "<div id=\"result-box\" class=\"alert\" style=\"display:none\"></div>\n"
                + "<form class=\"event-form\" id=\"event-form\">\n"

                + "  <div class=\"form-section\">\n"
                + "    <h3 class=\"section-title\">Event Settings</h3>\n"
                + "    <div class=\"form-row\">\n"
                + "      <div class=\"form-group\">\n"
                + "        <label for=\"provider\">Provider *</label>\n"
                + "        <select id=\"provider\" name=\"provider\" required>\n"
                + "          <option value=\"\">Select provider…</option>\n"
                + "          <option value=\"google\""    + ("google".equals(provider)    ? " selected" : "") + ">Google</option>\n"
                + "          <option value=\"microsoft\"" + ("microsoft".equals(provider) ? " selected" : "") + ">Microsoft</option>\n"
                + "          <option value=\"apple\""     + ("apple".equals(provider)     ? " selected" : "") + ">Apple</option>\n"
                + "          <option value=\"caldav\""    + ("caldav".equals(provider)    ? " selected" : "") + ">CalDAV</option>\n"
                + "        </select>\n"
                + "      </div>\n"
                + "      <div class=\"form-group\">\n"
                + "        <label for=\"mode\">Update / Delete Mode</label>\n"
                + "        <select id=\"mode\" name=\"mode\">\n"
                + "          <option value=\"this\">This event only</option>\n"
                + "          <option value=\"following\">This and following</option>\n"
                + "          <option value=\"all\">All events in series</option>\n"
                + "        </select>\n"
                + "      </div>\n"
                + "    </div>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"eventId\">Event ID</label>\n"
                + "      <input type=\"text\" id=\"eventId\" name=\"eventId\" value=\"" + h(eventId != null ? eventId : "") + "\" placeholder=\"Leave blank to create a new event\">\n"
                + "      <div class=\"help-text\">Leave blank to create · fill in to update/delete</div>\n"
                + "    </div>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"recurringEventId\">Recurring Event ID</label>\n"
                + "      <input type=\"text\" id=\"recurringEventId\" name=\"recurringEventId\" value=\"" + h(st.recurringEventId) + "\" placeholder=\"Only for recurring event instances\">\n"
                + "      <div class=\"help-text\">Only needed when editing a specific instance of a recurring event</div>\n"
                + "    </div>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"calendarId\">Calendar *</label>\n"
                + "      <select id=\"calendarId\" name=\"calendarId\" required>\n"
                + "        <option value=\"\">Select a calendar…</option>\n"
                + calOptions
                + "      </select>\n"
                + "    </div>\n"
                + "  </div>\n"

                + "  <div class=\"form-section\">\n"
                + "    <h3 class=\"section-title\">Event Details</h3>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"title\">Title *</label>\n"
                + "      <input type=\"text\" id=\"title\" name=\"title\" value=\"" + h(evt != null ? evt.getTitle() : "Weekly Team Meeting") + "\" required>\n"
                + "    </div>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"description\">Description</label>\n"
                + "      <textarea id=\"description\" name=\"description\">" + h(evt != null ? evt.getDescription() : "Discuss project updates and blockers.") + "</textarea>\n"
                + "    </div>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"location\">Location</label>\n"
                + "      <input type=\"text\" id=\"location\" name=\"location\" value=\"" + h(evt != null ? evt.getLocation() : null) + "\" placeholder=\"Conference Room A\">\n"
                + "    </div>\n"
                + "    <div class=\"form-group\">\n"
                + "      <label for=\"attendees\">Attendees</label>\n"
                + "      <textarea id=\"attendees\" name=\"attendees\" placeholder=\"email1@example.com&#10;email2@example.com\">" + h(attendeeLines) + "</textarea>\n"
                + "      <div class=\"help-text\">One email address per line</div>\n"
                + "    </div>\n"
                + "  </div>\n"

                + "  <div class=\"form-section\">\n"
                + "    <h3 class=\"section-title\">Date &amp; Time</h3>\n"
                + "    <div class=\"checkbox-group\" style=\"margin-bottom:.9rem\">\n"
                + "      <input type=\"checkbox\" id=\"allDay\" name=\"allDay\"" + (evt != null && Boolean.TRUE.equals(evt.getAllDay()) ? " checked" : "") + ">\n"
                + "      <label for=\"allDay\">All-day event</label>\n"
                + "    </div>\n"
                + "    <div class=\"form-row\">\n"
                + "      <div class=\"form-group\">\n"
                + "        <label for=\"startDate\">Start *</label>\n"
                + "        <input type=\"datetime-local\" id=\"startDate\" name=\"startDate\" value=\"" + h(defaultStart) + "\" required>\n"
                + "      </div>\n"
                + "      <div class=\"form-group\">\n"
                + "        <label for=\"endDate\">End *</label>\n"
                + "        <input type=\"datetime-local\" id=\"endDate\" name=\"endDate\" value=\"" + h(defaultEnd) + "\" required>\n"
                + "      </div>\n"
                + "    </div>\n"
                + "  </div>\n"

                + recurrenceSection(st.recurrence, st.recurrenceIsOwn)

                + "  <div class=\"btn-group\">\n"
                + "    <button type=\"submit\" class=\"btn btn-primary\" id=\"submitBtn\">Create / Update Event</button>\n"
                + "    <button type=\"button\" class=\"btn btn-danger\" id=\"deleteBtn\" onclick=\"handleDelete()\">Delete Event</button>\n"
                + "  </div>\n"
                + "</form>\n"
                + "<script>window.CAL_DATA = " + calJson + ";</script>\n"
                + "<script src=\"/event-edit.js\"></script>\n";

        return layout("Event Edit", "event-edit", body, true);
    }

    // ── Loading an event into the edit page ──────────────────────────────────

    /**
     * What the edit page shows besides its defaults. {@code event} is the event being edited (null when none was
     * asked for or it cannot be read). {@code recurrence} is the rule to show: the event's own for a series master
     * ({@code recurrenceIsOwn}, so the form sends it back), else the rule of the occurrence's series, shown unticked.
     * {@code recurringEventId} is the series id the form's Recurring Event ID field starts with.
     */
    private static final class EditState {
        final CalendarEvent event;
        final EventRecurrence recurrence;
        final boolean recurrenceIsOwn;
        final String recurringEventId;

        EditState(CalendarEvent event, EventRecurrence recurrence, boolean recurrenceIsOwn, String recurringEventId) {
            this.event = event;
            this.recurrence = recurrence;
            this.recurrenceIsOwn = recurrenceIsOwn;
            this.recurringEventId = recurringEventId;
        }
    }

    /**
     * Reads the event being edited and the rule of its series: by id with single events false first (series
     * masters and single events), then as an occurrence. Whatever cannot be read leaves the old defaults.
     */
    private EditState loadEventForEdit(String provider, String calendarId, String eventId,
                                       String recurringEventId, String occurrenceStart) {
        CalendarEvent evt = findEvent(provider, calendarId, eventId, false, null, null);
        if (evt == null) evt = findOccurrence(provider, calendarId, eventId, occurrenceStart);
        String seriesId = recurringEventId != null ? recurringEventId : "";
        if (evt != null && evt.getRecurrence() != null) {
            return new EditState(evt, evt.getRecurrence(), true, seriesId);
        }
        if (seriesId.isEmpty() && evt != null && evt.getRecurringEventId() != null) seriesId = evt.getRecurringEventId();
        CalendarEvent series = findEvent(provider, calendarId, seriesId, false, null, null);
        return new EditState(evt, series != null ? series.getRecurrence() : null, false, seriesId);
    }

    /**
     * An occurrence needs single events true (false returns series masters and single events only), inside a day
     * either side of the start the events list passed; without a usable start, the API's default window.
     */
    private CalendarEvent findOccurrence(String provider, String calendarId, String eventId, String occurrenceStart) {
        OffsetDateTime around = null;
        if (occurrenceStart != null && !occurrenceStart.isEmpty()) {
            try { around = OffsetDateTime.parse(occurrenceStart); } catch (DateTimeParseException ignored) {}
        }
        return around == null
                ? findEvent(provider, calendarId, eventId, true, null, null)
                : findEvent(provider, calendarId, eventId, true, around.minusDays(1), around.plusDays(1));
    }

    /** One event by id; null when it is missing or cannot be read. */
    private CalendarEvent findEvent(String provider, String calendarId, String eventId, boolean singleEvents,
                                    OffsetDateTime start, OffsetDateTime end) {
        com.mobiscroll.connect.Provider p = EventApiBody.providerOf(provider);
        if (p == null || calendarId == null || calendarId.isEmpty() || eventId == null || eventId.isEmpty()) return null;
        try {
            EventsListResponse result = client.events().list(EventListParams.builder()
                    .eventIds(Map.of(p, Map.of(calendarId, List.of(eventId))))
                    .singleEvents(singleEvents)
                    .start(start).end(end)
                    .build());
            if (result == null || result.getEvents() == null) return null;
            for (CalendarEvent e : result.getEvents()) {
                if (eventId.equals(e.getId())) return e;
            }
            return null;
        } catch (MobiscrollConnectException ex) {
            return null;
        }
    }

    private static final DateTimeFormatter EDIT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    /** A {@code datetime-local} value in UTC (the form sends it back with a {@code Z}), or the fallback. */
    private static String editTime(OffsetDateTime t, String fallback) {
        return t == null ? fallback : t.withOffsetSameInstant(ZoneOffset.UTC).format(EDIT_TIME);
    }

    private static String joinInts(List<Integer> v) {
        return v == null ? "" : v.stream().map(String::valueOf).collect(Collectors.joining(","));
    }

    private static String selectedAttr(boolean selected) {
        return selected ? " selected" : "";
    }

    /**
     * The recurrence part of the edit form. {@code rec} is null for a new event (the form's defaults).
     * {@code own} ticks the box and opens the section: only when the rule belongs to the event being edited.
     */
    private static String recurrenceSection(EventRecurrence rec, boolean own) {
        String label = own ? "Recurrence" : rec != null ? "Recurrence (loaded from the series)" : "Add Recurrence";
        String frequency = rec != null ? rec.getFrequency() : null;
        String weekStart = rec != null ? rec.getWeekStart() : null;
        String interval = rec != null && rec.getInterval() != null ? String.valueOf(rec.getInterval()) : "1";
        String count = rec == null ? "3" : rec.getCount() != null ? String.valueOf(rec.getCount()) : "";
        String byDay = rec == null ? "MO,TU,WE,TH,FR,SA,SU" : rec.getByDay() != null ? String.join(",", rec.getByDay()) : "";

        StringBuilder sb = new StringBuilder();
        sb.append("  <div class=\"form-section\">\n")
          .append("    <div class=\"recurrence-toggle\" onclick=\"toggleRecurrence()\">\n")
          .append("      <input type=\"checkbox\" id=\"recurrenceEnabled\" name=\"recurrenceEnabled\" onclick=\"event.stopPropagation();toggleRecurrence()\"")
          .append(own ? " checked" : "").append(">\n")
          .append("      <label for=\"recurrenceEnabled\">").append(h(label)).append("</label>\n")
          .append("    </div>\n");
        if (rec != null && !own) {
            sb.append("    <div class=\"help-text\">The rule of this occurrence's series. Tick the box to send it, with the mode \"This and following\" or \"All events in series\".</div>\n");
        }
        if (rec != null && rec.isLossy()) {
            sb.append("    <div class=\"help-text\">This rule has parts Connect cannot describe; sending it back is refused. Change it before saving.</div>\n");
        }
        sb.append("    <div id=\"recurrenceContent\" class=\"recurrence-content").append(own ? " show" : "").append("\">\n")
          .append("      <div class=\"form-row\">\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"frequency\">Frequency</label>\n")
          .append("          <select id=\"frequency\" name=\"frequency\">\n");
        for (String[] f : new String[][]{{"DAILY", "Daily"}, {"WEEKLY", "Weekly"}, {"MONTHLY", "Monthly"}, {"YEARLY", "Yearly"}}) {
            sb.append("            <option value=\"").append(f[0]).append("\"").append(selectedAttr(f[0].equals(frequency))).append(">").append(f[1]).append("</option>\n");
        }
        sb.append("          </select>\n")
          .append("        </div>\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"interval\">Interval</label>\n")
          .append("          <input type=\"number\" id=\"interval\" name=\"interval\" value=\"").append(h(interval)).append("\" min=\"1\">\n")
          .append("          <div class=\"help-text\">Repeat every N days/weeks/months</div>\n")
          .append("        </div>\n")
          .append("      </div>\n")
          .append("      <div class=\"form-row\">\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"count\">Count</label>\n")
          .append("          <input type=\"number\" id=\"count\" name=\"count\" value=\"").append(h(count)).append("\" min=\"1\">\n")
          .append("          <div class=\"help-text\">Number of occurrences (ignored when Until is set)</div>\n")
          .append("        </div>\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"until\">Until</label>\n")
          .append("          <input type=\"text\" id=\"until\" name=\"until\" value=\"").append(h(rec != null ? rec.getUntil() : null)).append("\" placeholder=\"20271231T235959Z\">\n")
          .append("          <div class=\"help-text\">Last possible start: YYYYMMDDTHHMMSSZ (UTC) or YYYYMMDD</div>\n")
          .append("        </div>\n")
          .append("      </div>\n")
          .append("      <div class=\"form-group\">\n")
          .append("        <label for=\"byDay\">By Day</label>\n")
          .append("        <input type=\"text\" id=\"byDay\" name=\"byDay\" value=\"").append(h(byDay)).append("\" placeholder=\"MO,TU,WE,TH,FR\">\n")
          .append("        <div class=\"help-text\">Comma-separated: SU,MO,TU,WE,TH,FR,SA; monthly or yearly can take an ordinal, e.g. 2TU or -1FR</div>\n")
          .append("      </div>\n")
          .append("      <div class=\"form-row\">\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"byMonthDay\">By Month Day</label>\n")
          .append("          <input type=\"text\" id=\"byMonthDay\" name=\"byMonthDay\" value=\"").append(h(joinInts(rec != null ? rec.getByMonthDay() : null))).append("\" placeholder=\"15\">\n")
          .append("          <div class=\"help-text\">Comma-separated days of the month, e.g. 1,15 or -1 for the last</div>\n")
          .append("        </div>\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"byMonth\">By Month</label>\n")
          .append("          <input type=\"text\" id=\"byMonth\" name=\"byMonth\" value=\"").append(h(joinInts(rec != null ? rec.getByMonth() : null))).append("\" placeholder=\"3\">\n")
          .append("          <div class=\"help-text\">Comma-separated months, 1-12</div>\n")
          .append("        </div>\n")
          .append("      </div>\n")
          .append("      <div class=\"form-row\">\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"bySetPos\">By Set Position</label>\n")
          .append("          <input type=\"text\" id=\"bySetPos\" name=\"bySetPos\" value=\"").append(h(joinInts(rec != null ? rec.getBySetPos() : null))).append("\" placeholder=\"-1\">\n")
          .append("          <div class=\"help-text\">Comma-separated positions within each period, e.g. -1 for the last</div>\n")
          .append("        </div>\n")
          .append("        <div class=\"form-group\">\n")
          .append("          <label for=\"weekStart\">Week Start</label>\n")
          .append("          <select id=\"weekStart\" name=\"weekStart\">\n")
          .append("            <option value=\"\">Default (Monday)</option>\n");
        for (String[] d : new String[][]{{"MO", "Monday"}, {"TU", "Tuesday"}, {"WE", "Wednesday"}, {"TH", "Thursday"}, {"FR", "Friday"}, {"SA", "Saturday"}, {"SU", "Sunday"}}) {
            sb.append("            <option value=\"").append(d[0]).append("\"").append(selectedAttr(d[0].equals(weekStart))).append(">").append(d[1]).append("</option>\n");
        }
        sb.append("          </select>\n")
          .append("        </div>\n")
          .append("      </div>\n")
          .append("    </div>\n")
          .append("  </div>\n\n");
        return sb.toString();
    }

    // ── API: events (JSON, called by event-edit.js) ──────────────────────────

    @PostMapping(value = "/api/events", consumes = "application/json", produces = "application/json")
    public ResponseEntity<?> apiCreate(@RequestBody EventApiBody body, HttpServletRequest req, HttpServletResponse res) {
        TokenResponse tokens = readTokens(req);
        if (tokens == null) return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        bind(tokens, res);
        try {
            CalendarEvent evt = client.events().create(body.toCreateData());
            return ResponseEntity.ok(evt);
        } catch (Exception ex) {
            return sdkError(ex);
        }
    }

    @PutMapping(value = "/api/events", consumes = "application/json", produces = "application/json")
    public ResponseEntity<?> apiUpdate(@RequestBody EventApiBody body, HttpServletRequest req, HttpServletResponse res) {
        TokenResponse tokens = readTokens(req);
        if (tokens == null) return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        bind(tokens, res);
        try {
            CalendarEvent evt = client.events().update(body.toUpdateData());
            return ResponseEntity.ok(evt);
        } catch (Exception ex) {
            return sdkError(ex);
        }
    }

    @DeleteMapping(value = "/api/events", consumes = "application/json", produces = "application/json")
    public ResponseEntity<?> apiDelete(@RequestBody EventApiBody body, HttpServletRequest req, HttpServletResponse res) {
        TokenResponse tokens = readTokens(req);
        if (tokens == null) return ResponseEntity.status(401).body(Map.of("error", "Not authenticated"));
        bind(tokens, res);
        try {
            client.events().delete(body.toDeleteParams());
            return ResponseEntity.ok(Map.of("success", true));
        } catch (Exception ex) {
            return sdkError(ex);
        }
    }

    /**
     * Answers an SDK error with the status the API's error means, so the browser sees what the API said (a refused
     * rule is a 400, an expired token a 401, a provider outage a 502). The SDK's own argument errors (a missing
     * required id) are a 400; anything else is a 500. A validation error also carries the API's {@code reason}
     * ({@code recurrence_invalid}, {@code recurrence_unsupported}) when it has one.
     */
    private static ResponseEntity<Map<String, Object>> sdkError(Exception ex) {
        int status;
        String message = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        if (ex instanceof ValidationException) {
            status = 400;
        } else if (ex instanceof CalendarPermissionException) { // before authentication: it extends it
            status = 403;
        } else if (ex instanceof AuthenticationException) {
            status = 401;
        } else if (ex instanceof NotFoundException) {
            status = 404;
        } else if (ex instanceof RateLimitException) {
            status = 429;
        } else if (ex instanceof ServerException || ex instanceof NetworkException) {
            status = 502;
        } else if (ex instanceof IllegalArgumentException || ex instanceof NullPointerException) {
            // Builders reject a missing required value (provider, calendarId, eventId ...).
            status = 400;
            if (ex instanceof NullPointerException && ex.getMessage() != null) message = "Missing required value: " + ex.getMessage();
        } else {
            status = 500;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        if (ex instanceof ValidationException && ((ValidationException) ex).getReason() != null) {
            body.put("reason", ((ValidationException) ex).getReason());
        }
        return ResponseEntity.status(status).body(body);
    }

    // ── Shared request body for /api/events ─────────────────────────────────

    public static class EventApiBody {
        public String provider;
        public String calendarId;
        public String eventId;
        public String recurringEventId;
        public String title;
        public String description;
        public String location;
        public String start;
        public String end;
        public Boolean allDay;
        public List<String> attendees;
        public String updateMode;
        public String deleteMode;
        public RecurrenceBody recurrence;

        EventCreateData toCreateData() {
            EventCreateData.Builder b = EventCreateData.builder()
                    .provider(providerOf(provider))
                    .calendarId(calendarId)
                    .title(title)
                    .description(description)
                    .location(location)
                    .allDay(allDay)
                    .attendees(attendees)
                    .recurrence(toRule(recurrence));
            if (start != null) b.start(OffsetDateTime.parse(start));
            if (end   != null) b.end(OffsetDateTime.parse(end));
            return b.build();
        }

        EventUpdateData toUpdateData() {
            EventUpdateData.Builder b = EventUpdateData.builder()
                    .provider(providerOf(provider))
                    .calendarId(calendarId)
                    .eventId(eventId)
                    .recurringEventId(blankToNull(recurringEventId))
                    .updateMode(blankToNull(updateMode))
                    .title(title)
                    .description(description)
                    .location(location)
                    .allDay(allDay)
                    .attendees(attendees)
                    .recurrence(toRule(recurrence));
            if (start != null) b.start(OffsetDateTime.parse(start));
            if (end   != null) b.end(OffsetDateTime.parse(end));
            return b.build();
        }

        EventDeleteParams toDeleteParams() {
            return EventDeleteParams.builder()
                    .provider(providerOf(provider))
                    .calendarId(calendarId)
                    .eventId(eventId)
                    .recurringEventId(blankToNull(recurringEventId))
                    .deleteMode(blankToNull(deleteMode))
                    .build();
        }

        private static String blankToNull(String s) {
            return s == null || s.isEmpty() ? null : s;
        }

        /** The form's recurrence as the SDK's rule; none without a frequency. */
        private static RecurrenceRule toRule(RecurrenceBody r) {
            if (r == null || r.frequency == null || r.frequency.isEmpty()) return null;
            return RecurrenceRule.builder()
                    .frequency(r.frequency)
                    .interval(r.interval)
                    .count(r.count)
                    .until(blankToNull(r.until))
                    .byDay(r.byDay)
                    .byMonthDay(r.byMonthDay)
                    .byMonth(r.byMonth)
                    .bySetPos(r.bySetPos)
                    .weekStart(blankToNull(r.weekStart))
                    .build();
        }

        private static com.mobiscroll.connect.Provider providerOf(String s) {
            if (s == null) return null;
            switch (s.toLowerCase()) {
                case "google":    return com.mobiscroll.connect.Provider.GOOGLE;
                case "microsoft": return com.mobiscroll.connect.Provider.MICROSOFT;
                case "apple":     return com.mobiscroll.connect.Provider.APPLE;
                case "caldav":    return com.mobiscroll.connect.Provider.CALDAV;
                default:          return null;
            }
        }
    }

    public static class RecurrenceBody {
        public String frequency;
        public Integer interval;
        public Integer count;
        public String until;
        public List<String> byDay;
        public List<Integer> byMonthDay;
        public List<Integer> byMonth;
        public List<Integer> bySetPos;
        public String weekStart;
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private static String calendarDisplayName(Calendar c) {
        if (c.getTitle() != null && !c.getTitle().isEmpty()) return c.getTitle();
        // Fall back to additional fields the provider may return under a different key.
        for (String key : new String[]{"name", "displayName", "title"}) {
            Object v = c.getAdditional().get(key);
            if (v instanceof String && !((String) v).isEmpty()) return (String) v;
        }
        return c.getId() != null ? c.getId() : "";
    }

    private static OffsetDateTime parseOrDefault(String s, OffsetDateTime def) {
        if (s == null || s.isEmpty()) return def;
        try { return OffsetDateTime.parse(s + ":00Z"); } catch (Exception ignored) {}
        try { return OffsetDateTime.parse(s); } catch (Exception ignored) {}
        return def;
    }
}
