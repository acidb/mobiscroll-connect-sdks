package com.mobiscroll.connect;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mobiscroll.connect.exceptions.ValidationException;
import com.mobiscroll.connect.internal.JsonMapperHolder;
import com.mobiscroll.connect.models.CalendarEvent;
import com.mobiscroll.connect.models.EventConferenceData;
import com.mobiscroll.connect.models.EventCreateData;
import com.mobiscroll.connect.models.EventUpdateData;
import com.mobiscroll.connect.models.RecurrenceRule;
import com.mobiscroll.connect.models.WebhookEvent;
import com.mobiscroll.connect.support.ClientFactory;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * These tests use only identifiers that exist in Java SDK 1.7.x: they pin the behaviour of existing inputs, so
 * they pass before and after the recurrence changes of 1.8.0. The golden strings are the output of 1.7.x
 * (HEAD before the change), with the SDK's own mapper and with a plain mapper as a customer might configure it.
 */
class RecurrenceCompatTest {

    private final ObjectMapper sdk = JsonMapperHolder.get();
    private final ObjectMapper plain = new ObjectMapper().registerModule(new JavaTimeModule());
    private MockWebServer server;

    @BeforeEach void setUp() throws Exception {
        server = new MockWebServer();
        server.start();
    }

    @AfterEach void tearDown() throws Exception {
        server.shutdown();
    }

    private static final String GOLD_UPFULL_SDK =
            "{\"provider\":\"google\",\"calendarId\":\"c1\",\"eventId\":\"occ\",\"recurringEventId\":\"ser\",\"updateMode\":\"following\",\"title\":\"T <&>\",\"description\":\"D\",\"location\":\"L\",\"start\":\"2027-03-09T10:00:00Z\",\"end\":\"2027-03-09T11:00:00Z\",\"allDay\":false,\"attendees\":[\"a@x.com\"],\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":2,\"count\":5,\"until\":\"20271231T000000Z\",\"byDay\":[\"2TU\",\"-1FR\"],\"byMonthDay\":[1,2],\"byMonth\":[3]},\"custom\":{\"k\":\"v\"},\"availability\":\"busy\",\"privacy\":\"private\",\"status\":\"confirmed\",\"conference\":\"https://m.example/x\",\"conferenceData\":{\"autoGenerate\":true,\"provider\":\"google\"}}";

    private static final String GOLD_UPFULL_PLAIN =
            "{\"provider\":\"google\",\"calendarId\":\"c1\",\"eventId\":\"occ\",\"recurringEventId\":\"ser\",\"updateMode\":\"following\",\"title\":\"T <&>\",\"description\":\"D\",\"location\":\"L\",\"start\":1804586400.000000000,\"end\":1804590000.000000000,\"allDay\":false,\"attendees\":[\"a@x.com\"],\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":2,\"count\":5,\"until\":\"20271231T000000Z\",\"byDay\":[\"2TU\",\"-1FR\"],\"byMonthDay\":[1,2],\"byMonth\":[3]},\"custom\":{\"k\":\"v\"},\"availability\":\"busy\",\"privacy\":\"private\",\"status\":\"confirmed\",\"conference\":\"https://m.example/x\",\"conferenceData\":{\"autoGenerate\":true,\"provider\":\"google\"}}";

    private static final String GOLD_UPMIN_SDK =
            "{\"provider\":\"google\",\"calendarId\":\"c\",\"eventId\":\"e\"}";

    private static final String GOLD_UPMIN_PLAIN =
            "{\"provider\":\"google\",\"calendarId\":\"c\",\"eventId\":\"e\"}";

    private static final String GOLD_UPREC_SDK =
            "{\"provider\":\"google\",\"calendarId\":\"c\",\"eventId\":\"e\",\"recurrence\":{\"frequency\":\"WEEKLY\",\"byDay\":[\"MO\"]}}";

    private static final String GOLD_UPREC_PLAIN =
            "{\"provider\":\"google\",\"calendarId\":\"c\",\"eventId\":\"e\",\"recurrence\":{\"frequency\":\"WEEKLY\",\"byDay\":[\"MO\"]}}";

    private static final String GOLD_CR_SDK =
            "{\"provider\":\"google\",\"calendarId\":\"c1\",\"title\":\"T\",\"description\":\"D\",\"location\":\"L\",\"start\":\"2027-03-09T10:00:00Z\",\"end\":\"2027-03-09T11:00:00Z\",\"allDay\":false,\"attendees\":[\"a@x.com\"],\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":2,\"count\":5,\"until\":\"20271231T000000Z\",\"byDay\":[\"2TU\",\"-1FR\"],\"byMonthDay\":[1,2],\"byMonth\":[3]},\"custom\":{\"k\":\"v\"},\"availability\":\"busy\",\"privacy\":\"private\",\"status\":\"confirmed\",\"conference\":\"https://m.example/x\",\"conferenceData\":{\"autoGenerate\":true,\"provider\":\"google\"}}";

    private static final String GOLD_CR_PLAIN =
            "{\"provider\":\"google\",\"calendarId\":\"c1\",\"title\":\"T\",\"description\":\"D\",\"location\":\"L\",\"start\":1804586400.000000000,\"end\":1804590000.000000000,\"allDay\":false,\"attendees\":[\"a@x.com\"],\"recurrence\":{\"frequency\":\"MONTHLY\",\"interval\":2,\"count\":5,\"until\":\"20271231T000000Z\",\"byDay\":[\"2TU\",\"-1FR\"],\"byMonthDay\":[1,2],\"byMonth\":[3]},\"custom\":{\"k\":\"v\"},\"availability\":\"busy\",\"privacy\":\"private\",\"status\":\"confirmed\",\"conference\":\"https://m.example/x\",\"conferenceData\":{\"autoGenerate\":true,\"provider\":\"google\"}}";

    private static final String GOLD_CRMIN_SDK =
            "{\"provider\":\"google\",\"calendarId\":\"c1\",\"title\":\"T\",\"start\":\"2027-03-09T10:00:00Z\",\"end\":\"2027-03-09T11:00:00Z\"}";

    private static final String GOLD_CRMIN_PLAIN =
            "{\"provider\":\"google\",\"calendarId\":\"c1\",\"title\":\"T\",\"start\":1804586400.000000000,\"end\":1804590000.000000000}";

    private static final String GOLD_RULEFULL_SDK =
            "{\"frequency\":\"MONTHLY\",\"interval\":2,\"count\":5,\"until\":\"20271231T000000Z\",\"byDay\":[\"2TU\",\"-1FR\"],\"byMonthDay\":[1,2],\"byMonth\":[3]}";

    private static final String GOLD_RULEFULL_PLAIN =
            "{\"frequency\":\"MONTHLY\",\"interval\":2,\"count\":5,\"until\":\"20271231T000000Z\",\"byDay\":[\"2TU\",\"-1FR\"],\"byMonthDay\":[1,2],\"byMonth\":[3]}";

    private static final String GOLD_RULEMIN_SDK =
            "{\"frequency\":\"DAILY\"}";

    private static final String GOLD_RULEMIN_PLAIN =
            "{\"frequency\":\"DAILY\"}";

    private static final String GOLD_EV_SDK =
            "{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\",\"recurringEventId\":\"ser\",\"title\":\"T\",\"location\":\"L\",\"start\":\"2027-03-09T10:00:00Z\",\"end\":\"2027-03-09T11:00:00Z\",\"allDay\":false,\"color\":\"#fff\",\"custom\":{\"k\":\"v\"},\"conference\":\"https://m\",\"availability\":\"busy\",\"privacy\":\"public\",\"status\":\"confirmed\",\"link\":\"https://l\",\"description\":\"D\",\"conferenceData\":{\"a\":1},\"lastModified\":\"2026-03-10T13:36:08.000Z\"}";

    private static final String GOLD_EV_PLAIN =
            "{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\",\"recurringEventId\":\"ser\",\"title\":\"T\",\"location\":\"L\",\"start\":1804586400.000000000,\"end\":1804590000.000000000,\"allDay\":false,\"color\":\"#fff\",\"attendees\":null,\"custom\":{\"k\":\"v\"},\"conference\":\"https://m\",\"availability\":\"busy\",\"privacy\":\"public\",\"status\":\"confirmed\",\"link\":\"https://l\",\"original\":null,\"description\":\"D\",\"conferenceData\":{\"a\":1},\"lastModified\":\"2026-03-10T13:36:08.000Z\"}";

    private static final String GOLD_WE_SDK =
            "{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\",\"recurringEventId\":\"ser\",\"title\":\"T\",\"location\":\"L\",\"start\":\"2027-03-09T10:00:00Z\",\"end\":\"2027-03-09T11:00:00Z\",\"allDay\":false,\"color\":\"#fff\",\"custom\":{\"k\":\"v\"},\"conference\":\"https://m\",\"availability\":\"busy\",\"privacy\":\"public\",\"status\":\"confirmed\",\"link\":\"https://l\",\"description\":\"D\",\"conferenceData\":{\"a\":1},\"lastModified\":\"2026-03-10T13:36:08.000Z\",\"changeType\":\"updated\"}";

    private static final String GOLD_WE_PLAIN =
            "{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\",\"recurringEventId\":\"ser\",\"title\":\"T\",\"location\":\"L\",\"start\":1804586400.000000000,\"end\":1804590000.000000000,\"allDay\":false,\"color\":\"#fff\",\"attendees\":null,\"custom\":{\"k\":\"v\"},\"conference\":\"https://m\",\"availability\":\"busy\",\"privacy\":\"public\",\"status\":\"confirmed\",\"link\":\"https://l\",\"original\":null,\"description\":\"D\",\"conferenceData\":{\"a\":1},\"lastModified\":\"2026-03-10T13:36:08.000Z\",\"changeType\":\"updated\"}";

    private static final OffsetDateTime START = OffsetDateTime.of(2027, 3, 9, 10, 0, 0, 0, ZoneOffset.UTC);

    /** The 7-argument constructor of 1.7.x. */
    private static RecurrenceRule fullRule() {
        return new RecurrenceRule("MONTHLY", 2, 5, "20271231T000000Z", List.of("2TU", "-1FR"), List.of(1, 2), List.of(3));
    }

    private static Map<String, Object> custom() {
        Map<String, Object> custom = new LinkedHashMap<>();
        custom.put("k", "v");
        return custom;
    }

    private static EventUpdateData updateFull() {
        return EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c1").eventId("occ")
                .recurringEventId("ser").updateMode("following").title("T <&>").description("D").location("L")
                .start(START).end(START.plusHours(1)).allDay(false).attendees(List.of("a@x.com")).recurrence(fullRule())
                .custom(custom()).availability("busy").privacy("private").status("confirmed")
                .conference("https://m.example/x")
                .conferenceData(EventConferenceData.builder().autoGenerate(true).provider("google").build()).build();
    }

    private static EventUpdateData updateMin() {
        return EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c").eventId("e").build();
    }

    private static EventUpdateData updateRecurrenceOnly() {
        return EventUpdateData.builder().provider(Provider.GOOGLE).calendarId("c").eventId("e")
                .recurrence(RecurrenceRule.builder().frequency("WEEKLY").byDay(List.of("MO")).build()).build();
    }

    private static EventCreateData createFull() {
        return EventCreateData.builder().provider(Provider.GOOGLE).calendarId("c1").title("T").start(START)
                .end(START.plusHours(1)).description("D").location("L").allDay(false).attendees(List.of("a@x.com"))
                .custom(custom()).availability("busy").privacy("private").status("confirmed")
                .conference("https://m.example/x")
                .conferenceData(EventConferenceData.builder().autoGenerate(true).provider("google").build())
                .recurrence(fullRule()).build();
    }

    private static EventCreateData createMin() {
        return EventCreateData.builder().provider(Provider.GOOGLE).calendarId("c1").title("T").start(START)
                .end(START.plusHours(1)).build();
    }

    /** The 21-argument constructor of 1.7.x. */
    private static CalendarEvent legacyEvent() {
        return new CalendarEvent("e1", Provider.GOOGLE, "c1", "ser", "T", "L", START, START.plusHours(1), false, "#fff",
                null, custom(), "https://m", "busy", "public", "confirmed", "https://l", null, "D", Map.of("a", 1),
                "2026-03-10T13:36:08.000Z");
    }

    /** The 22-argument constructor of 1.7.x. */
    private static WebhookEvent legacyWebhookEvent() {
        return new WebhookEvent("e1", Provider.GOOGLE, "c1", "ser", "T", "L", START, START.plusHours(1), false, "#fff",
                null, custom(), "https://m", "busy", "public", "confirmed", "https://l", null, "D", Map.of("a", 1),
                "2026-03-10T13:36:08.000Z", "updated");
    }

    @Test void existingInputsSerializeAsInV17WithTheSdkMapper() throws Exception {
        assertThat(sdk.writeValueAsString(updateFull())).isEqualTo(GOLD_UPFULL_SDK);
        assertThat(sdk.writeValueAsString(updateMin())).isEqualTo(GOLD_UPMIN_SDK);
        assertThat(sdk.writeValueAsString(updateRecurrenceOnly())).isEqualTo(GOLD_UPREC_SDK);
        assertThat(sdk.writeValueAsString(createFull())).isEqualTo(GOLD_CR_SDK);
        assertThat(sdk.writeValueAsString(createMin())).isEqualTo(GOLD_CRMIN_SDK);
        assertThat(sdk.writeValueAsString(fullRule())).isEqualTo(GOLD_RULEFULL_SDK);
        assertThat(sdk.writeValueAsString(RecurrenceRule.builder().frequency("DAILY").build()))
                .isEqualTo(GOLD_RULEMIN_SDK);
        assertThat(sdk.writeValueAsString(legacyEvent())).isEqualTo(GOLD_EV_SDK);
        assertThat(sdk.writeValueAsString(legacyWebhookEvent())).isEqualTo(GOLD_WE_SDK);
    }

    @Test void existingInputsSerializeAsInV17WithAPlainMapper() throws Exception {
        assertThat(plain.writeValueAsString(updateFull())).isEqualTo(GOLD_UPFULL_PLAIN);
        assertThat(plain.writeValueAsString(updateMin())).isEqualTo(GOLD_UPMIN_PLAIN);
        assertThat(plain.writeValueAsString(updateRecurrenceOnly())).isEqualTo(GOLD_UPREC_PLAIN);
        assertThat(plain.writeValueAsString(createFull())).isEqualTo(GOLD_CR_PLAIN);
        assertThat(plain.writeValueAsString(createMin())).isEqualTo(GOLD_CRMIN_PLAIN);
        assertThat(plain.writeValueAsString(fullRule())).isEqualTo(GOLD_RULEFULL_PLAIN);
        assertThat(plain.writeValueAsString(RecurrenceRule.builder().frequency("DAILY").build()))
                .isEqualTo(GOLD_RULEMIN_PLAIN);
        // The plain mapper writes the null fields of an event; a new recurrence getter must not add one.
        assertThat(plain.writeValueAsString(legacyEvent())).isEqualTo(GOLD_EV_PLAIN);
        assertThat(plain.writeValueAsString(legacyWebhookEvent())).isEqualTo(GOLD_WE_PLAIN);
    }

    @Test void requestBodiesOfExistingInputsAreUnchanged() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        server.enqueue(new MockResponse().setBody("{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        server.enqueue(new MockResponse().setBody("{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        MobiscrollConnectClient client = ClientFactory.withMockAndCredentials(server);

        client.events().update(updateFull());
        client.events().update(updateMin());
        client.events().create(createFull());

        assertThat(server.takeRequest().getBody().readUtf8()).isEqualTo(GOLD_UPFULL_SDK);
        assertThat(server.takeRequest().getBody().readUtf8()).isEqualTo(GOLD_UPMIN_SDK);
        assertThat(server.takeRequest().getBody().readUtf8()).isEqualTo(GOLD_CR_SDK);
    }

    @Test void updateSendsNoRecurrenceKeyWhenAbsent() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"e1\",\"provider\":\"google\",\"calendarId\":\"c1\"}"));
        MobiscrollConnectClient client = ClientFactory.withMockAndCredentials(server);

        client.events().update(EventUpdateData.builder()
                .provider(Provider.GOOGLE).calendarId("c1").eventId("e1").title("x").build());

        JsonNode sent = sdk.readTree(server.takeRequest().getBody().readUtf8());
        assertThat(sent.has("recurrence")).isFalse();
    }

    @Test void theOldPublicConstructorsStillWork() throws Exception {
        RecurrenceRule rule = new RecurrenceRule("WEEKLY", 1, null, null, List.of("MO"), null, null);
        assertThat(rule.getFrequency()).isEqualTo("WEEKLY");

        CalendarEvent event = legacyEvent();
        assertThat(event.getId()).isEqualTo("e1");
        assertThat(event.getLastModified()).isEqualTo("2026-03-10T13:36:08.000Z");

        WebhookEvent webhookEvent = legacyWebhookEvent();
        assertThat(webhookEvent.getChangeType()).isEqualTo("updated");

        ValidationException error = new ValidationException("bad", sdk.readTree("{\"field\":\"title\"}"));
        assertThat(error.getMessage()).isEqualTo("bad");
        assertThat(error.getDetails().get("field").asText()).isEqualTo("title");
    }

    @Test void aValidationErrorWithoutACodeKeepsMessageAndDetails() {
        server.enqueue(new MockResponse().setResponseCode(400)
                .setBody("{\"message\":\"title is required\",\"details\":{\"field\":\"title\"}}"));
        MobiscrollConnectClient client = ClientFactory.withMockAndCredentials(server);

        assertThatThrownBy(() -> client.events().update(updateMin()))
                .isInstanceOf(ValidationException.class)
                .satisfies(t -> {
                    ValidationException ve = (ValidationException) t;
                    assertThat(ve.getMessage()).isEqualTo("title is required");
                    assertThat(ve.getDetails().get("field").asText()).isEqualTo("title");
                });
    }

    @Test void anEventToleratesUnknownRecurrenceFields() throws Exception {
        CalendarEvent event = sdk.readValue(
                "{\"id\":\"m\",\"provider\":\"google\",\"calendarId\":\"c\",\"title\":\"T\","
                        + "\"recurrence\":{\"frequency\":\"DAILY\",\"somethingNew\":{\"a\":1}}}",
                CalendarEvent.class);
        assertThat(event.getId()).isEqualTo("m");
    }
}
