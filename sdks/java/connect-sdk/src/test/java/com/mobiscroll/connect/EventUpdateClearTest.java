package com.mobiscroll.connect;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.mobiscroll.connect.internal.JsonMapperHolder;
import com.mobiscroll.connect.models.EventField;
import com.mobiscroll.connect.models.EventUpdateData;
import com.mobiscroll.connect.support.ClientFactory;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** IMP-13: {@code clear(...)} sends {@code null} for the named fields and changes nothing else. */
class EventUpdateClearTest {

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

    private static EventUpdateData.Builder base() {
        return EventUpdateData.builder().provider(Provider.CALDAV).calendarId("c").eventId("e");
    }

    @Test void everyFieldIsWrittenAsNullAfterTheOtherProperties() throws Exception {
        EventUpdateData data = base().clear(EventField.values()).build();
        String expected = "{\"provider\":\"caldav\",\"calendarId\":\"c\",\"eventId\":\"e\",\"title\":null,\"description\":null,"
                + "\"location\":null,\"attendees\":null,\"custom\":null,\"availability\":null,\"privacy\":null,\"status\":null,"
                + "\"conference\":null}";
        assertThat(sdk.writeValueAsString(data)).isEqualTo(expected);
        // A caller's plain mapper writes the same.
        assertThat(plain.writeValueAsString(data)).isEqualTo(expected);
    }

    @Test void aFieldThatIsAlsoSetIsWrittenOnlyOnceAsNullAndOthersStay() throws Exception {
        EventUpdateData data = base().title("kept").description("set and cleared").custom(Map.of("k", "v"))
                .clear(EventField.DESCRIPTION, EventField.CUSTOM).clear(EventField.DESCRIPTION).build();
        String expected = "{\"provider\":\"caldav\",\"calendarId\":\"c\",\"eventId\":\"e\",\"title\":\"kept\",\"description\":null,\"custom\":null}";
        assertThat(sdk.writeValueAsString(data)).isEqualTo(expected);
        assertThat(plain.writeValueAsString(data)).isEqualTo(expected);
    }

    @Test void withoutClearTheBodyIsUnchanged() throws Exception {
        assertThat(sdk.writeValueAsString(base().build())).isEqualTo("{\"provider\":\"caldav\",\"calendarId\":\"c\",\"eventId\":\"e\"}");
        assertThat(base().build().getClear()).isEmpty();
    }

    @Test void theRequestCarriesTheNulls() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"e\",\"provider\":\"caldav\",\"calendarId\":\"c\"}"));
        MobiscrollConnectClient client = ClientFactory.withMockAndCredentials(server);

        client.events().update(base().clear(EventField.TITLE, EventField.CONFERENCE).build());

        assertThat(server.takeRequest().getBody().readUtf8())
                .isEqualTo("{\"provider\":\"caldav\",\"calendarId\":\"c\",\"eventId\":\"e\",\"title\":null,\"conference\":null}");
    }
}
