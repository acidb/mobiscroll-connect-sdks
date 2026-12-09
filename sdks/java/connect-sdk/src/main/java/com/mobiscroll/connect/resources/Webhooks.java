package com.mobiscroll.connect.resources;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mobiscroll.connect.ApiClient;
import com.mobiscroll.connect.WebhookVerifier;
import com.mobiscroll.connect.exceptions.MobiscrollConnectException;
import com.mobiscroll.connect.exceptions.WebhookVerificationException;
import com.mobiscroll.connect.exceptions.WebhookVerificationException.Reason;
import com.mobiscroll.connect.internal.JsonMapperHolder;
import com.mobiscroll.connect.internal.WebhookKeyStore;
import com.mobiscroll.connect.models.VerifyWebhookSignatureOptions;
import com.mobiscroll.connect.models.WebhookDelivery;
import com.mobiscroll.connect.models.WebhookSubscribeParams;
import com.mobiscroll.connect.models.WebhookSubscribeResponse;
import com.mobiscroll.connect.models.WebhookUnsubscribeParams;
import com.mobiscroll.connect.models.WebhookUnsubscribeResponse;
import okhttp3.HttpUrl;

/** Webhooks resource: subscribe/unsubscribe calendar change notifications and verify deliveries. */
public final class Webhooks {

    private final ApiClient api;

    public Webhooks(ApiClient api) {
        this.api = api;
    }

    /**
     * Subscribe to change notifications for a calendar. Pass the calendar's real ID from
     * {@code calendars().list()}; an alias such as {@code primary} creates a duplicate subscription.
     *
     * <p>{@code singleEvents(false)} creates the channel in series mode: a changed recurring series is
     * delivered as its master event, followed by its edited occurrences, instead of every occurrence.
     * {@code true} delivers every occurrence on a Google calendar; Outlook, iCloud and CalDAV deliver the
     * series master only. When omitted, the channel keeps the mode of the subscription it replaces, otherwise the application's
     * setting applies. The response's {@code getSingleEvents()} is the mode the channel was created with
     * ({@code false} is series mode).
     *
     * <pre>{@code
     * // Series mode: a changed series arrives as its master and its edited occurrences
     * WebhookSubscribeResponse seriesMode = client.webhooks().subscribeWebhook(WebhookSubscribeParams.builder()
     *     .provider(Provider.GOOGLE)
     *     .calendarId("work@company.com")
     *     .singleEvents(false)
     *     .build());
     * }</pre>
     *
     * @throws MobiscrollConnectException when a {@code channelId} you supplied is already in use by another
     *                                    user (HTTP 409)
     */
    public WebhookSubscribeResponse subscribeWebhook(WebhookSubscribeParams params) {
        return api.post("/subscribe-webhook", params, new TypeReference<WebhookSubscribeResponse>() {});
    }

    /**
     * Unsubscribe a previously created webhook channel. A {@code 200} response is final: on a
     * provider-side unsubscribe failure (e.g. an already-expired subscription) the server still
     * returns {@code success: true} with an explanatory message, after removing the local mapping.
     *
     * <p>Use the current channel ID: Connect replaces it when it renews a subscription, so take it from the
     * latest delivery's {@code getMetadata().getChannelId()}.
     */
    public WebhookUnsubscribeResponse unsubscribeWebhook(WebhookUnsubscribeParams params) {
        return api.post("/unsubscribe-webhook", params, new TypeReference<WebhookUnsubscribeResponse>() {});
    }

    /**
     * Same as {@link #verifyWebhook(byte[], Map)} for a body held as a string; it is encoded as UTF-8.
     * Prefer the {@code byte[]} overload when the framework gives you the bytes.
     */
    public WebhookDelivery verifyWebhook(String payload, Map<String, ?> headers) {
        if (payload == null) {
            throw new WebhookVerificationException("Pass the raw request body", Reason.INVALID_PAYLOAD);
        }
        return verifyWebhook(payload.getBytes(StandardCharsets.UTF_8), headers);
    }

    /**
     * Verify that a webhook delivery came from Mobiscroll Connect, and parse it.
     *
     * <p>Fetches the public keys from {@code /.well-known/webhook-keys} on first use and caches them for
     * the whole process, refreshing them as the endpoint's {@code Cache-Control} allows. When no
     * signature matches, it re-fetches the keys once (at most once a minute) before rejecting, so a key
     * rotation never rejects genuine deliveries. The configured {@code webhookPublicKey} is used only
     * when the endpoint cannot be reached. Blocks the calling thread while the keys are fetched.
     *
     * <pre>
     * &#64;PostMapping("/webhooks/mobiscroll")
     * ResponseEntity&lt;Void&gt; webhook(&#64;RequestBody byte[] body, &#64;RequestHeader Map&lt;String, String&gt; headers) {
     *     WebhookDelivery delivery;
     *     try {
     *         delivery = client.webhooks().verifyWebhook(body, headers);
     *     } catch (WebhookVerificationException e) {
     *         // 503 lets Connect retry when the keys could not be loaded; 401 is final.
     *         return ResponseEntity.status(e.getReason() == Reason.NO_PUBLIC_KEYS ? 503 : 401).build();
     *     }
     *     handleDelivery(delivery);
     *     return ResponseEntity.noContent().build();
     * }
     * </pre>
     *
     * @param payload the raw request body, exactly as received
     * @param headers the request headers, looked up case-insensitively; values may be {@code String}s or
     *                collections of them, so both {@code Map<String, String>} and
     *                {@code Map<String, List<String>>} work
     * @return the parsed delivery
     * @throws WebhookVerificationException when the delivery is not verified; respond with 503 when the reason
     *                                      is {@link Reason#NO_PUBLIC_KEYS} (Connect retries) and with 401
     *                                      otherwise (Connect does not retry)
     */
    public WebhookDelivery verifyWebhook(byte[] payload, Map<String, ?> headers) {
        WebhookKeyStore store = WebhookKeyStore.forUrl(keysUrl());
        String pinnedKey = api.getConfig().getWebhookPublicKey();

        try {
            verify(payload, headers, keysOrPinned(store.getKeys(), pinnedKey));
        } catch (WebhookVerificationException e) {
            boolean retryable = e.getReason() == Reason.NO_MATCHING_SIGNATURE
                    || e.getReason() == Reason.NO_PUBLIC_KEYS;
            if (!retryable || !store.canRefetch()) {
                throw e;
            }
            store.refresh();
            verify(payload, headers, keysOrPinned(store.getKeys(), pinnedKey));
        }

        try {
            ObjectMapper mapper = JsonMapperHolder.get();
            JsonNode root = mapper.readTree(payload);
            if (root instanceof ObjectNode) {
                convertConferences((ObjectNode) root);
            }
            WebhookDelivery delivery = root == null ? null : mapper.treeToValue(root, WebhookDelivery.class);
            if (delivery == null) {
                throw new WebhookVerificationException("Webhook payload is empty", Reason.INVALID_PAYLOAD);
            }
            return delivery;
        } catch (IOException e) {
            throw new WebhookVerificationException("Webhook payload is not valid JSON", Reason.INVALID_PAYLOAD);
        }
    }

    /**
     * Converts each event's {@code conference} object, as deliveries carry it, to what {@code CalendarEvent}
     * holds: {@code conference} is the join URL and {@code conferenceData} the REST shape. Strings and
     * {@code null} are left as they are, and an event's own non-null {@code conferenceData} is never replaced.
     */
    private static void convertConferences(ObjectNode delivery) {
        JsonNode events = delivery.get("events");
        if (events == null || !events.isArray()) {
            return;
        }
        String deliveryProvider = textOrNull(delivery.get("provider"));
        for (JsonNode node : events) {
            if (!(node instanceof ObjectNode)) {
                continue;
            }
            ObjectNode event = (ObjectNode) node;
            JsonNode conference = event.get("conference");
            if (conference == null || conference.isNull() || conference.isTextual()) {
                continue;
            }
            if (!conference.isObject()) {
                throw new WebhookVerificationException(
                        "Webhook payload is not valid: conference must be a string or an object", Reason.INVALID_PAYLOAD);
            }

            String url = textOrNull(conference.get("url"));
            if (url == null || url.isEmpty()) {
                event.putNull("conference");
            } else {
                event.put("conference", url);
            }
            JsonNode existing = event.get("conferenceData");
            if (existing != null && !existing.isNull()) {
                continue;
            }

            String eventProvider = textOrNull(event.get("provider"));
            String conferenceProvider = textOrNull(conference.get("provider"));
            if (conferenceProvider == null || conferenceProvider.isEmpty()) {
                conferenceProvider = inferConferenceProvider(
                        eventProvider == null || eventProvider.isEmpty() ? deliveryProvider : eventProvider);
            }

            ObjectNode conferenceData = JsonNodeFactory.instance.objectNode();
            if (conferenceProvider != null) {
                conferenceData.put("provider", conferenceProvider);
            }
            JsonNode autoGenerate = conference.get("autoGenerate");
            if (autoGenerate != null && autoGenerate.isBoolean()) {
                conferenceData.put("autoGenerate", autoGenerate.booleanValue());
            }
            JsonNode data = conference.get("data");
            if (data != null && data.isObject()) {
                conferenceData.setAll((ObjectNode) data);
            }
            if (conferenceData.size() > 0) {
                event.set("conferenceData", conferenceData);
            }
        }
    }

    private static String textOrNull(JsonNode node) {
        return node != null && node.isTextual() ? node.textValue() : null;
    }

    private static String inferConferenceProvider(String calendarProvider) {
        if (calendarProvider == null) {
            return null;
        }
        switch (calendarProvider.toLowerCase(Locale.ROOT)) {
            case "google": return "google-meet";
            case "microsoft": return "teams";
            case "apple":
            case "caldav": return "caldav";
            default: return null;
        }
    }

    private static void verify(byte[] payload, Map<String, ?> headers, List<String> keys) {
        WebhookVerifier.verifyWebhookSignature(payload, headers, keys, VerifyWebhookSignatureOptions.builder()
                .now(WebhookKeyStore.currentTimeMillis() / 1000)
                .build());
    }

    private static List<String> keysOrPinned(List<String> keys, String pinnedKey) {
        return keys.isEmpty() && pinnedKey != null && !pinnedKey.isEmpty() ? List.of(pinnedKey) : keys;
    }

    private String keysUrl() {
        HttpUrl base = HttpUrl.parse(api.getBaseUrl());
        if (base == null) {
            throw new MobiscrollConnectException("Invalid base URL: " + api.getBaseUrl());
        }
        return base.newBuilder()
                .encodedPath(WebhookKeyStore.KEYS_PATH)
                .query(null)
                .fragment(null)
                .build()
                .toString();
    }
}
