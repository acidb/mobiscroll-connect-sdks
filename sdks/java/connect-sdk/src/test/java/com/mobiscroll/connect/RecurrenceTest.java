package com.mobiscroll.connect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mobiscroll.connect.exceptions.ValidationException;
import com.mobiscroll.connect.internal.JsonMapperHolder;
import com.mobiscroll.connect.models.CalendarEvent;
import com.mobiscroll.connect.models.EventCreateData;
import com.mobiscroll.connect.models.EventListParams;
import com.mobiscroll.connect.models.EventRecurrence;
import com.mobiscroll.connect.models.EventUpdateData;
import com.mobiscroll.connect.models.EventsListResponse;
import com.mobiscroll.connect.models.RecurrenceRule;
import com.mobiscroll.connect.models.WebhookEvent;
import com.mobiscroll.connect.support.ClientFactory;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Recurrence in Java SDK 1.8.0: rules to write, {@link EventRecurrence} to read, removing a rule, the error reason. */
class RecurrenceTest {

    private static final String SERIES_MASTER = "{\"id\":\"series123\",\"provider\":\"google\",\"calendarId\":\"primary\","
            + "\"title\":\"Review\",\"start\":\"2027-03-09T10:00:00.000Z\",\"end\":\"2027-03-09T11:00:00.000Z\","
            + "\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":1,\"byDay\":[\"MO\",\"TU\",\"WE\",\"TH\",\"FR\"],"
            + "\"bySetPos\":[-1],\"weekStart\":\"MO\",\"exceptions\":[\"20270427T080000Z\",\"20270528T080000Z\"],"
            + "\"lossy\":true}}";

    private static final OffsetDateTime START = OffsetDateTime.of(2027, 3, 9, 10, 0, 0, 0, ZoneOffset.UTC);

    private final ObjectMapper mapper = JsonMapperHolder.get();
    private MockWebServer server;
    private MobiscrollConnectClient client;

    @BeforeEach void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
        client = ClientFactory.withMockAndCredentials(server);
    }

    @AfterEach void tearDown() throws Exception {
        server.shutdown();
    }

    private JsonNode takeBody() throws Exception {
        return mapper.readTree(takeRawBody());
    }

    private String takeRawBody() throws Exception {
        return server.takeRequest().getBody().readUtf8();
    }

    // ---- the rule to write -------------------------------------------------------------------------------------

    @Test void createSendsWeekStartBySetPosAndOrdinalByDay() throws Exception {
        server.enqueue(new MockResponse().setBody(SERIES_MASTER));

        CalendarEvent created = client.events().create(EventCreateData.builder()
                .provider(Provider.GOOGLE).calendarId("primary").title("Review")
                .start(START).end(START.plusHours(1))
                .recurrence(RecurrenceRule.builder().frequency("MONTHLY")
                        .byDay(List.of("MO", "TU", "WE", "TH", "FR")).bySetPos(List.of(-1)).weekStart("SU").build())
                .build());

        assertThat(takeRawBody()).isEqualTo(
                "{\"provider\":\"google\",\"calendarId\":\"primary\",\"title\":\"Review\","
                        + "\"start\":\"2027-03-09T10:00:00Z\",\"end\":\"2027-03-09T11:00:00Z\","
                        + "\"recurrence\":{\"frequency\":\"MONTHLY\",\"byDay\":[\"MO\",\"TU\",\"WE\",\"TH\",\"FR\"],"
                        + "\"bySetPos\":[-1],\"weekStart\":\"SU\"}}");
        assertThat(created.getRecurrence()).isNotNull();
        assertThat(created.getRecurrence().getExceptions()).hasSize(2);

        server.enqueue(new MockResponse().setBody(SERIES_MASTER));
        client.events().create(EventCreateData.builder()
                .provider(Provider.GOOGLE).calendarId("primary").title("Pay day").start(START).end(START.plusHours(1))
                .recurrence(RecurrenceRule.builder().frequency("MONTHLY").byDay(List.of("2TU", "-1FR")).build())
                .build());
        assertThat(takeRawBody()).contains("\"byDay\":[\"2TU\",\"-1FR\"]");
    }

    @Test void theRuleBuilderAndTheNineArgumentConstructorCarryTheNewFields() throws Exception {
        RecurrenceRule built = RecurrenceRule.builder().frequency("YEARLY").interval(2).count(4)
                .byDay(List.of("-1FR")).byMonthDay(List.of(1)).byMonth(List.of(3)).bySetPos(List.of(1))
                .weekStart("SU").build();
        RecurrenceRule constructed = new RecurrenceRule("YEARLY", 2, 4, null, List.of("-1FR"), List.of(1), List.of(3),
                List.of(1), "SU");

        assertThat(built.getBySetPos()).containsExactly(1);
        assertThat(built.getWeekStart()).isEqualTo("SU");
        assertThat(mapper.writeValueAsString(constructed)).isEqualTo(mapper.writeValueAsString(built));
        assertThat(mapper.writeValueAsString(built)).isEqualTo(
                "{\"frequency\":\"YEARLY\",\"interval\":2,\"count\":4,\"byDay\":[\"-1FR\"],\"byMonthDay\":[1],"
                        + "\"byMonth\":[3],\"bySetPos\":[1],\"weekStart\":\"SU\"}");

        RecurrenceRule read = mapper.readValue(mapper.writeValueAsString(built), RecurrenceRule.class);
        assertThat(read.getBySetPos()).containsExactly(1);
        assertThat(read.getWeekStart()).isEqualTo("SU");

        // The 1.7.x constructor leaves both new fields out.
        RecurrenceRule old = new RecurrenceRule("DAILY", null, null, null, null, null, null);
        assertThat(old.getBySetPos()).isNull();
        assertThat(old.getWeekStart()).isNull();
    }

    // ---- the recurrence to read --------------------------------------------------------------------------------

    @Test void listReturnsRecurrenceOnMastersOnly() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"events\":[" + SERIES_MASTER + ","
                + "{\"id\":\"series123_20270309\",\"provider\":\"google\",\"calendarId\":\"primary\",\"title\":\"Review\","
                + "\"recurringEventId\":\"series123\"},"
                + "{\"id\":\"single\",\"provider\":\"google\",\"calendarId\":\"primary\",\"title\":\"Once\"},"
                + "{\"id\":\"fast\",\"provider\":\"microsoft\",\"calendarId\":\"cal\",\"title\":\"Every 30 min\","
                + "\"recurrence\":{\"exceptions\":[],\"lossy\":true}},"
                + "{\"id\":\"cal1\",\"provider\":\"apple\",\"calendarId\":\"cal\",\"title\":\"Daily\","
                + "\"recurrence\":{\"frequency\":\"DAILY\",\"count\":3,\"until\":\"20271231T000000Z\"}}]}"));

        EventsListResponse resp = client.events().list(EventListParams.builder().singleEvents(false).build());

        assertThat(resp.getEvents()).hasSize(5);
        EventRecurrence master = resp.getEvents().get(0).getRecurrence();
        assertThat(master.getFrequency()).isEqualTo("MONTHLY");
        assertThat(master.getInterval()).isEqualTo(1);
        assertThat(master.getCount()).isNull();
        assertThat(master.getUntil()).isNull();
        assertThat(master.getByDay()).containsExactly("MO", "TU", "WE", "TH", "FR");
        assertThat(master.getByMonthDay()).isNull();
        assertThat(master.getByMonth()).isNull();
        assertThat(master.getBySetPos()).containsExactly(-1);
        assertThat(master.getWeekStart()).isEqualTo("MO");
        assertThat(master.getExceptions()).containsExactly("20270427T080000Z", "20270528T080000Z");
        assertThat(master.isLossy()).isTrue();

        CalendarEvent occurrence = resp.getEvents().get(1);
        assertThat(occurrence.getRecurrence()).isNull();
        assertThat(occurrence.getRecurringEventId()).isEqualTo("series123");
        assertThat(resp.getEvents().get(2).getRecurrence()).isNull();

        EventRecurrence fast = resp.getEvents().get(3).getRecurrence();
        assertThat(fast.getFrequency()).isNull();
        assertThat(fast.isLossy()).isTrue();
        assertThat(fast.getExceptions()).isEmpty();

        EventRecurrence daily = resp.getEvents().get(4).getRecurrence();
        assertThat(daily.getCount()).isEqualTo(3);
        assertThat(daily.getUntil()).isEqualTo("20271231T000000Z");
        assertThat(daily.isLossy()).isFalse();
        assertThat(daily.getExceptions()).isEmpty();
    }

    @Test void anEventWithRecurrenceNoLongerKeepsItInTheAdditionalMap() throws Exception {
        CalendarEvent event = mapper.readValue(SERIES_MASTER, CalendarEvent.class);
        assertThat(event.getRecurrence()).isNotNull();
        assertThat(event.getAdditional()).doesNotContainKey("recurrence");
    }

    @Test void theRecurrenceIsImmutableAndReadsAbsentFieldsAsEmpty() throws Exception {
        EventRecurrence r = mapper.readValue(
                "{\"frequency\":\"DAILY\",\"exceptions\":null,\"lossy\":null,\"somethingNew\":{\"a\":1}}",
                EventRecurrence.class);
        assertThat(r.getFrequency()).isEqualTo("DAILY");
        assertThat(r.getExceptions()).isEmpty();
        assertThat(r.isLossy()).isFalse();
        assertThat(r.getByDay()).isNull();
        assertThatThrownBy(() -> r.getExceptions().add("x")).isInstanceOf(UnsupportedOperationException.class);
        // Unknown fields are ignored even by a mapper that is not the SDK's.
        assertThat(new ObjectMapper().readValue("{\"frequency\":\"DAILY\",\"somethingNew\":1}", EventRecurrence.class)
                .getFrequency()).isEqualTo("DAILY");

        List<String> source = new ArrayList<>(List.of("20270427T080000Z"));
        List<String> byDay = new ArrayList<>(List.of("MO"));
        EventRecurrence copy = new EventRecurrence("WEEKLY", null, null, null, byDay, null, null, null, null, source, null);
        source.add("changed");
        byDay.add("TU");
        assertThat(copy.getExceptions()).containsExactly("20270427T080000Z");
        assertThat(copy.getByDay()).containsExactly("MO");
        assertThatThrownBy(() -> copy.getByDay().add("x")).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test void toRuleSendsTheRuleBackWithoutExceptionsOrLossy() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"events\":[" + SERIES_MASTER + "]}"));
        CalendarEvent master = client.events().list(EventListParams.builder().singleEvents(false).build())
                .getEvents().get(0);

        server.enqueue(new MockResponse().setBody(SERIES_MASTER));
        client.events().update(EventUpdateData.builder()
                .provider(master.getProvider()).calendarId(master.getCalendarId()).eventId(master.getId())
                .recurrence(master.getRecurrence().toRule()).build());

        server.takeRequest(); // the list
        assertThat(takeRawBody()).isEqualTo(
                "{\"provider\":\"google\",\"calendarId\":\"primary\",\"eventId\":\"series123\",\"recurrence\":"
                        + "{\"frequency\":\"MONTHLY\",\"interval\":1,\"byDay\":[\"MO\",\"TU\",\"WE\",\"TH\",\"FR\"],"
                        + "\"bySetPos\":[-1],\"weekStart\":\"MO\"}}");
    }

    @Test void toRuleCopiesEveryRuleField() {
        EventRecurrence r = new EventRecurrence("YEARLY", 2, 4, "20301231", List.of("-1FR"), List.of(1), List.of(3),
                List.of(1), "SU", List.of("20270427T080000Z"), true);

        RecurrenceRule rule = r.toRule();

        assertThat(rule.getFrequency()).isEqualTo("YEARLY");
        assertThat(rule.getInterval()).isEqualTo(2);
        assertThat(rule.getCount()).isEqualTo(4);
        assertThat(rule.getUntil()).isEqualTo("20301231");
        assertThat(rule.getByDay()).containsExactly("-1FR");
        assertThat(rule.getByMonthDay()).containsExactly(1);
        assertThat(rule.getByMonth()).containsExactly(3);
        assertThat(rule.getBySetPos()).containsExactly(1);
        assertThat(rule.getWeekStart()).isEqualTo("SU");
        // The rule shares nothing with the recurrence: changing its list leaves the recurrence as it was.
        rule.getByDay().add("MO");
        assertThat(r.getByDay()).containsExactly("-1FR");

        RecurrenceRule empty = new EventRecurrence("DAILY", null, null, null, null, null, null, null, null, null, null).toRule();
        assertThat(empty.getByDay()).isNull();
        assertThat(empty.getBySetPos()).isNull();
        assertThat(empty.getInterval()).isNull();
        // A rule repeating more often than daily has no frequency, so neither does its rule.
        assertThat(new EventRecurrence(null, null, null, null, null, null, null, null, null, null, true).toRule()
                .getFrequency()).isNull();
    }

    @Test void theEventConstructorsCarryTheRecurrence() {
        EventRecurrence r = new EventRecurrence("DAILY", null, null, null, null, null, null, null, null, null, false);
        CalendarEvent event = new CalendarEvent("e", Provider.GOOGLE, "c", null, "T", null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, r);
        WebhookEvent webhookEvent = new WebhookEvent("e", Provider.GOOGLE, "c", null, "T", null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, "updated", r);

        assertThat(event.getRecurrence()).isSameAs(r);
        assertThat(webhookEvent.getRecurrence()).isSameAs(r);
        assertThat(webhookEvent.getChangeType()).isEqualTo("updated");
    }

    @Test void aSerializedEventWithRecurrenceReadsBack() throws Exception {
        CalendarEvent event = mapper.readValue(SERIES_MASTER, CalendarEvent.class);
        CalendarEvent back = mapper.readValue(mapper.writeValueAsString(event), CalendarEvent.class);
        assertThat(back.getRecurrence().getExceptions()).containsExactly("20270427T080000Z", "20270528T080000Z");
        assertThat(back.getRecurrence().isLossy()).isTrue();
        assertThat(back.getRecurrence().getBySetPos()).containsExactly(-1);
    }

    // ---- removing a rule on update -----------------------------------------------------------------------------

    @Test void updateRemoveRecurrenceSendsNull() throws Exception {
        server.enqueue(new MockResponse().setBody(
                "{\"id\":\"series123\",\"provider\":\"google\",\"calendarId\":\"primary\",\"title\":\"Review\"}"));

        CalendarEvent updated = client.events().update(EventUpdateData.builder()
                .provider(Provider.GOOGLE).calendarId("primary").eventId("series123").title("Review")
                .removeRecurrence().build());

        assertThat(updated.getRecurrence()).isNull();
        RecordedRequest req = server.takeRequest();
        assertThat(req.getMethod()).isEqualTo("PUT");
        assertThat(req.getPath()).isEqualTo("/api/event");
        assertThat(req.getBody().readUtf8()).isEqualTo(
                "{\"provider\":\"google\",\"calendarId\":\"primary\",\"eventId\":\"series123\",\"title\":\"Review\","
                        + "\"recurrence\":null}");
    }

    @Test void updateRemoveRecurrenceKeepsEveryOtherField() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        server.enqueue(new MockResponse().setBody("{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        EventUpdateData.Builder fields = EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1")
                .eventId("occ").recurringEventId("ser").updateMode("following").title("T").description("D")
                .location("L").start(START).end(START.plusHours(1)).allDay(false).attendees(List.of("a@x.com"))
                .custom(Map.of("k", "v")).availability("busy").privacy("private").status("confirmed")
                .conference("https://m.example/x");

        client.events().update(fields.build());
        client.events().update(fields.removeRecurrence().build());

        JsonNode without = takeBody();
        JsonNode removing = takeBody();
        assertThat(without.has("recurrence")).isFalse();
        assertThat(removing.get("recurrence").isNull()).isTrue();
        ((com.fasterxml.jackson.databind.node.ObjectNode) removing).remove("recurrence");
        assertThat(removing).isEqualTo(without);
    }

    @Test void updateSendsNoRecurrenceKeyWhenRemoveIsFalseOrUnset() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        server.enqueue(new MockResponse().setBody("{\"id\":\"e\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));

        EventUpdateData unset = EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1").eventId("e").build();
        EventUpdateData explicitFalse = EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1")
                .eventId("e").removeRecurrence(false).build();
        assertThat(unset.isRemoveRecurrence()).isFalse();
        assertThat(explicitFalse.isRemoveRecurrence()).isFalse();
        client.events().update(unset);
        client.events().update(explicitFalse);

        assertThat(takeBody().has("recurrence")).isFalse();
        assertThat(takeBody().has("recurrence")).isFalse();
    }

    @Test void removeRecurrenceIsNotAJsonFieldOfItsOwn() throws Exception {
        EventUpdateData data = EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1").eventId("e")
                .removeRecurrence().build();
        assertThat(data.isRemoveRecurrence()).isTrue();
        assertThat(data.getRecurrence()).isNull();
        assertThat(mapper.writeValueAsString(data)).doesNotContain("removeRecurrence")
                .isEqualTo("{\"provider\":\"google\",\"calendarId\":\"c1\",\"eventId\":\"e\",\"recurrence\":null}");
    }

    @Test void theLastCallWinsOnTheBuilderFlag() {
        EventUpdateData data = EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1").eventId("e")
                .removeRecurrence().removeRecurrence(false)
                .recurrence(RecurrenceRule.builder().frequency("DAILY").build()).build();
        assertThat(data.isRemoveRecurrence()).isFalse();
        assertThat(data.getRecurrence().getFrequency()).isEqualTo("DAILY");
    }

    @Test void updateRemoveRecurrenceIsRetriedAfterATokenRefresh() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(401).setBody("{\"error\":\"expired\"}"));
        server.enqueue(new MockResponse().setBody(
                "{\"access_token\":\"access-2\",\"token_type\":\"Bearer\",\"expires_in\":3600,\"refresh_token\":\"refresh-2\"}"));
        server.enqueue(new MockResponse().setBody("{\"id\":\"series123\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));

        client.events().update(EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1")
                .eventId("series123").removeRecurrence().build());

        RecordedRequest first = server.takeRequest();
        server.takeRequest(); // the refresh
        RecordedRequest retry = server.takeRequest();
        assertThat(first.getBody().readUtf8()).endsWith("\"recurrence\":null}");
        assertThat(retry.getBody().readUtf8()).endsWith("\"recurrence\":null}");
        assertThat(retry.getHeader("Authorization")).isEqualTo("Bearer access-2");
    }

    @Test void removeRecurrenceWithARecurrenceIsAValidationErrorAndSendsNoRequest() {
        RecurrenceRule rule = RecurrenceRule.builder().frequency("DAILY").build();

        assertThatThrownBy(() -> EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1").eventId("e1")
                .recurrence(rule).removeRecurrence().build())
                .isInstanceOf(ValidationException.class)
                .satisfies(t -> assertThat(((ValidationException) t).getReason()).isNull());
        // Whichever is set last, and with the explicit form.
        assertThatThrownBy(() -> EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1").eventId("e1")
                .removeRecurrence(true).recurrence(rule).build())
                .isInstanceOf(ValidationException.class);
        assertThat(server.getRequestCount()).isZero();
    }

    // ---- update modes ------------------------------------------------------------------------------------------

    @Test void updateFollowingReturnsTheNewSeries() throws Exception {
        server.enqueue(new MockResponse().setBody(
                "{\"id\":\"newSeries456\",\"provider\":\"google\",\"calendarId\":\"primary\",\"title\":\"Review\","
                        + "\"recurrence\":{\"frequency\":\"WEEKLY\",\"exceptions\":[],\"lossy\":false}}"));

        CalendarEvent updated = client.events().update(EventUpdateData.builder()
                .provider(Provider.GOOGLE).calendarId("primary").eventId("occurrence789")
                .recurringEventId("series123").updateMode("following").location("Room B").build());

        assertThat(updated.getId()).isEqualTo("newSeries456");
        assertThat(updated.getRecurrence().getFrequency()).isEqualTo("WEEKLY");
        JsonNode body = takeBody();
        assertThat(body.get("eventId").asText()).isEqualTo("occurrence789");
        assertThat(body.get("recurringEventId").asText()).isEqualTo("series123");
        assertThat(body.get("updateMode").asText()).isEqualTo("following");
    }

    @Test void updateReplacesTheRuleWhenRecurrenceIsSet() throws Exception {
        server.enqueue(new MockResponse().setBody(SERIES_MASTER));

        client.events().update(EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("primary")
                .eventId("series123")
                .recurrence(RecurrenceRule.builder().frequency("WEEKLY").weekStart("SU").bySetPos(List.of(1)).build())
                .build());

        assertThat(takeRawBody()).isEqualTo(
                "{\"provider\":\"google\",\"calendarId\":\"primary\",\"eventId\":\"series123\","
                        + "\"recurrence\":{\"frequency\":\"WEEKLY\",\"bySetPos\":[1],\"weekStart\":\"SU\"}}");
    }

    // ---- the error reason --------------------------------------------------------------------------------------

    private ValidationException failWith(int status, String body) {
        server.enqueue(new MockResponse().setResponseCode(status).setBody(body));
        MobiscrollConnectClient c = ClientFactory.withMockAndCredentials(server);
        try {
            c.events().update(EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c").eventId("e")
                    .recurrence(RecurrenceRule.builder().frequency("DAILY").build()).build());
        } catch (ValidationException e) {
            return e;
        }
        throw new AssertionError("expected a ValidationException");
    }

    @Test void aCodeBecomesTheReasonAndTheMessageStays() {
        ValidationException invalid = failWith(400, "{\"message\":\"bad rule\",\"code\":\"recurrence_invalid\"}");
        assertThat(invalid.getReason()).isEqualTo("recurrence_invalid");
        assertThat(invalid.getMessage()).isEqualTo("bad rule");

        assertThat(failWith(400, "{\"message\":\"cannot store\",\"code\":\"recurrence_unsupported\"}").getReason())
                .isEqualTo("recurrence_unsupported");
        assertThat(failWith(422, "{\"message\":\"bad rule\",\"code\":\"recurrence_invalid\"}").getReason())
                .isEqualTo("recurrence_invalid");
    }

    @Test void theReasonIsNullUnlessTheCodeIsAString() {
        for (String body : new String[] {
                "{\"message\":\"bad rule\"}",
                "{\"message\":\"bad rule\",\"code\":42}",
                "{\"message\":\"bad rule\",\"code\":null}",
                "{\"message\":\"bad rule\",\"code\":{\"x\":1}}",
                "{\"message\":\"bad rule\",\"code\":[\"recurrence_invalid\"]}",
                "Bad Request",
                ""}) {
            ValidationException e = failWith(400, body);
            assertThat(e.getReason()).as(body).isNull();
        }
    }

    @Test void theThreeArgumentConstructorSetsTheReason() {
        ValidationException e = new ValidationException("bad", null, "recurrence_invalid");
        assertThat(e.getReason()).isEqualTo("recurrence_invalid");
        assertThat(e.getDetails()).isNull();
    }

    @Test void otherStatusesAreNotAffectedByACode() {
        server.enqueue(new MockResponse().setResponseCode(403)
                .setBody("{\"message\":\"no scope\",\"code\":\"recurrence_invalid\"}"));
        assertThatThrownBy(() -> client.calendars().list())
                .isInstanceOf(com.mobiscroll.connect.exceptions.AuthenticationException.class);
    }
}
