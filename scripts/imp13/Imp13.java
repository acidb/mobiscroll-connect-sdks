/*
 * IMP-13 (1.8.0) live check for the Java SDK: EventUpdateData.builder().clear(...) removes the value of a field.
 *
 * Drives a RUNNING Connect on localhost through the SDK, on a CalDAV calendar you name (use a throwaway one):
 *   1. events().create() with title, description, location, custom, availability, privacy, status and conference set
 *   2. events().update() with only a new title            -> every other field keeps its value
 *   3. events().update() with clear(...) on the nine fields -> the values are removed / reset (1.7.x could not send null)
 *   4. events().delete(), then a read that must not find the event
 * Each step is read back with events().list(). The event is deleted even when a check fails.
 *
 * Usage (Java 17+; build first: `cd sdks/java && mvn -B -pl connect-sdk -am -DskipTests package`; CP = connect-sdk/target/classes
 * plus the dependency jars, from `mvn -pl connect-sdk dependency:build-classpath -Dmdep.outputFile=<file>`):
 *   CONNECT_TOKEN=<token> java -cp "$CP" scripts/imp13/Imp13.java --calendar='<caldav calendar id>' [--base=http://localhost:3000/api]
 * The token is read from the environment, never printed or written. Hosts other than localhost are refused.
 * Not checked here: the provider's own app, attendees (none on the event).
 */
import com.mobiscroll.connect.MobiscrollConnectClient;
import com.mobiscroll.connect.MobiscrollConnectConfig;
import com.mobiscroll.connect.Provider;
import com.mobiscroll.connect.models.CalendarEvent;
import com.mobiscroll.connect.models.EventCreateData;
import com.mobiscroll.connect.models.EventDeleteParams;
import com.mobiscroll.connect.models.EventField;
import com.mobiscroll.connect.models.EventListParams;
import com.mobiscroll.connect.models.EventUpdateData;
import com.mobiscroll.connect.models.TokenResponse;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

public class Imp13 {
    static int fails = 0;

    static String opt(String[] args, String name, String def) {
        for (String a : args) if (a.startsWith("--" + name + "=")) return a.substring(name.length() + 3);
        return def;
    }

    static void die(String m) {
        System.err.println(m);
        System.exit(2);
    }

    static String blank(Object v) {
        if (v == null) return null;
        String s = v.toString();
        return s.isEmpty() ? null : s;
    }

    static String iso(OffsetDateTime t) {
        return t == null ? null : t.withOffsetSameInstant(ZoneOffset.UTC).toString();
    }

    static Map<String, String> snap(CalendarEvent e) {
        if (e == null) return null;
        Map<String, String> m = new LinkedHashMap<>();
        m.put("title", blank(e.getTitle()));
        m.put("description", blank(e.getDescription()));
        m.put("location", blank(e.getLocation()));
        m.put("start", iso(e.getStart()));
        m.put("end", iso(e.getEnd()));
        Map<String, Object> c = e.getCustom();
        m.put("custom", c == null || c.isEmpty() ? null : new TreeMap<>(c).toString());
        m.put("availability", e.getAvailability());
        m.put("privacy", e.getPrivacy());
        m.put("status", e.getStatus());
        String conf = blank(e.getConference());
        if (conf == null && e.getConferenceData() != null) conf = blank(e.getConferenceData().get("url"));
        m.put("conference", conf);
        return m;
    }

    static void check(String name, String got, String want) {
        boolean ok = java.util.Objects.equals(got, want);
        if (!ok) fails++;
        System.out.printf("  %s %-14s %s%s%n", ok ? "ok  " : "FAIL", name, got == null ? "-" : got,
                ok ? "" : "   (expected " + (want == null ? "-" : want) + ")");
    }

    static final OffsetDateTime WIN_START = OffsetDateTime.parse("2027-02-20T00:00:00Z");
    static final OffsetDateTime WIN_END = OffsetDateTime.parse("2027-05-01T00:00:00Z");

    static Map<String, String> read(MobiscrollConnectClient client, Provider provider, String calendar, String id) {
        var r = client.events().list(EventListParams.builder()
                .start(WIN_START).end(WIN_END).calendarIds(Map.of(provider, List.of(calendar)))
                .singleEvents(false).pageSize(100).build());
        for (CalendarEvent e : r.getEvents()) if (id.equals(e.getId())) return snap(e);
        return null;
    }

    public static void main(String[] args) {
        String token = System.getenv("CONNECT_TOKEN");
        String calendar = opt(args, "calendar", null);
        String base = opt(args, "base", "http://localhost:3000/api").replaceAll("/+$", "");
        if (token == null || token.isEmpty()) die("Set CONNECT_TOKEN in the environment.");
        if (calendar == null) die("--calendar=<calendarId> is required.");
        if (!Pattern.compile("^https?://(localhost|127\\.0\\.0\\.1)(:\\d+)?(/|$)").matcher(base).find())
            die("Refusing " + base + ": only localhost.");
        Provider provider = Provider.CALDAV;

        MobiscrollConnectClient client = new MobiscrollConnectClient(MobiscrollConnectConfig.builder()
                .clientId("imp13").clientSecret("imp13").redirectUri("http://localhost/cb").baseUrl(base).build());
        client.setCredentials(new TokenResponse(token, "Bearer", 3600, null, null));

        String title = "zz-sdk-java " + Long.toString(System.currentTimeMillis(), 36);
        String id = null;
        try {
            CalendarEvent created = client.events().create(EventCreateData.builder()
                    .provider(provider).calendarId(calendar).title(title).description("zz description").location("zz location")
                    .start(OffsetDateTime.parse("2027-03-01T10:00:00Z")).end(OffsetDateTime.parse("2027-03-01T11:00:00Z"))
                    .custom(Map.of("k1", "one", "k2", "two")).availability("free").privacy("private").status("tentative")
                    .conference("https://example.com/zz-conn-meeting").build());
            id = created.getId();
            Map<String, String> before = read(client, provider, calendar, id);
            System.out.println("created " + id);

            System.out.println("\nupdate with only a new title: every other field keeps its value");
            client.events().update(EventUpdateData.builder().provider(provider).calendarId(calendar).eventId(id)
                    .title(title + " renamed").build());
            Map<String, String> kept = read(client, provider, calendar, id);
            check("title", kept.get("title"), title + " renamed");
            for (String f : before.keySet()) if (!f.equals("title")) check(f, kept.get(f), before.get(f));

            System.out.println("\nupdate with clear(...) on title, description, location, attendees, custom, availability, privacy, status, conference");
            client.events().update(EventUpdateData.builder().provider(provider).calendarId(calendar).eventId(id)
                    .clear(EventField.TITLE, EventField.DESCRIPTION, EventField.LOCATION, EventField.ATTENDEES,
                            EventField.CUSTOM, EventField.AVAILABILITY, EventField.PRIVACY, EventField.STATUS,
                            EventField.CONFERENCE)
                    .build());
            Map<String, String> after = read(client, provider, calendar, id);
            check("title", after.get("title"), null);
            check("description", after.get("description"), null);
            check("location", after.get("location"), null);
            check("custom", after.get("custom"), null);
            check("availability", after.get("availability"), "busy");
            check("privacy", after.get("privacy"), "public");
            check("status", after.get("status"), "confirmed");
            check("conference", after.get("conference"), null);
            check("start", after.get("start"), before.get("start"));
            check("end", after.get("end"), before.get("end"));
        } catch (Exception e) {
            fails++;
            System.err.println("ERROR " + e.getClass().getSimpleName() + " " + e.getMessage());
        } finally {
            if (id != null) {
                try {
                    client.events().delete(EventDeleteParams.builder().provider(provider).calendarId(calendar).eventId(id).build());
                } catch (Exception e) {
                    fails++;
                    System.err.println("cleanup failed: " + e.getMessage());
                }
                String gone;
                try {
                    gone = read(client, provider, calendar, id) == null ? "gone" : "still there";
                } catch (Exception e) {
                    gone = "unreadable";
                }
                check("deleted", gone, "gone");
            }
        }
        System.out.println(fails > 0 ? "\n" + fails + " FAIL" : "\nall ok");
        System.exit(fails > 0 ? 1 : 0);
    }
}
