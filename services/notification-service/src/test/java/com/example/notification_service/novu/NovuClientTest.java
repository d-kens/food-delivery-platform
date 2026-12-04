package com.example.notification_service.novu;

import co.novu.Novu;
import co.novu.models.components.CreateSubscriberRequestDto;
import co.novu.models.components.TriggerEventRequestDto;
import co.novu.models.errors.APIException;
import co.novu.models.operations.EventsControllerTriggerRequestBuilder;
import co.novu.models.operations.SubscribersControllerCreateSubscriberRequestBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.example.notification_service.user.UserEvent;
import org.mockito.ArgumentCaptor;

import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpResponse;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NovuClientTest {

    private Novu novu;
    private EventsControllerTriggerRequestBuilder triggerBuilder;
    private SubscribersControllerCreateSubscriberRequestBuilder createBuilder;
    private NovuClient client;

    @BeforeEach
    void setUp() {
        novu = mock(Novu.class, RETURNS_DEEP_STUBS);
        triggerBuilder = mock(EventsControllerTriggerRequestBuilder.class, RETURNS_DEEP_STUBS);
        createBuilder = mock(SubscribersControllerCreateSubscriberRequestBuilder.class, RETURNS_DEEP_STUBS);
        when(novu.trigger()).thenReturn(triggerBuilder);
        when(novu.subscribers().create()).thenReturn(createBuilder);
        when(triggerBuilder.idempotencyKey(any())).thenReturn(triggerBuilder);
        when(triggerBuilder.body(any())).thenReturn(triggerBuilder);
        when(createBuilder.failIfExists(any())).thenReturn(createBuilder);
        when(createBuilder.body(any())).thenReturn(createBuilder);

        client = new NovuClient(novu, JsonMapper.builder().build());
    }

    @Test
    void trigger_sendsWorkflowToSubscriberWithPayloadAndIdempotencyKey() {
        var payload = Map.<String, Object>of("orderId", "99");

        client.trigger("password-changed", "7", null, payload, "event-1:7");

        var captor = ArgumentCaptor.forClass(TriggerEventRequestDto.class);
        verify(triggerBuilder).idempotencyKey("event-1:7");
        verify(triggerBuilder).body(captor.capture());
        verify(triggerBuilder).call();
        var request = captor.getValue();
        assertThat(request.workflowId()).isEqualTo("password-changed");
        assertThat(request.to().string()).contains("7");
        assertThat(request.payload()).contains(payload);
        assertThat(request.transactionId()).contains("event-1:7");
    }

    @Test
    void trigger_sendsToGivenEmail_whenEmailIsSet() {
        client.trigger("VERIFY_EMAIL", "7", "jane@example.com", Map.of(), "event-1");

        var captor = ArgumentCaptor.forClass(TriggerEventRequestDto.class);
        verify(triggerBuilder).body(captor.capture());
        var subscriber = captor.getValue().to().subscriberPayloadDto().orElseThrow();
        assertThat(subscriber.subscriberId()).isEqualTo("7");
        assertThat(subscriber.email().get()).isEqualTo("jane@example.com");
    }

    @Test
    void upsertSubscriber_createsOrUpdatesSubscriber() {
        client.upsertSubscriber(new UserEvent("e1", "UserCreated", "42", "Jane", "Doe", "jane@example.com", null));

        var captor = ArgumentCaptor.forClass(CreateSubscriberRequestDto.class);
        verify(createBuilder).failIfExists(false);
        verify(createBuilder).body(captor.capture());
        verify(createBuilder).call();
        var request = captor.getValue();
        assertThat(request.subscriberId()).isEqualTo("42");
        assertThat(request.firstName().get()).isEqualTo("Jane");
        assertThat(request.lastName().get()).isEqualTo("Doe");
        assertThat(request.email().get()).isEqualTo("jane@example.com");
        assertThat(request.phone().get()).isNull();
        assertThat(request.locale().isPresent()).isFalse();
        assertThat(request.timezone().isPresent()).isFalse();
    }

    @Test
    void deleteSubscriber_deletesSubscriber() {
        client.deleteSubscriber("42");

        verify(novu.subscribers()).delete("42");
    }

    @Test
    void deleteSubscriber_ignoresMissingSubscriber() {
        when(novu.subscribers().delete("42")).thenThrow(novu(404));

        assertThatCode(() -> client.deleteSubscriber("42")).doesNotThrowAnyException();
    }

    @Test
    void deleteSubscriber_rethrowsOtherErrors() {
        when(novu.subscribers().delete("42")).thenThrow(novu(500));

        assertThatThrownBy(() -> client.deleteSubscriber("42"))
                .isInstanceOf(NovuRequestException.class)
                .isNotInstanceOf(NovuRejectedException.class)
                .hasMessage("Novu delete subscriber failed with status 500: no response body");
    }

    @Test
    void trigger_throwsRejectedWithNovuMessage_whenNovuRejectsRequest() {
        when(triggerBuilder.call()).thenThrow(novu(400,
                "{\"statusCode\":400,\"message\":\"Payload validation failed: expiresInHours: must be string\"}"));

        assertThatThrownBy(() -> client.trigger("VERIFY_EMAIL", "7", null, Map.of(), "event-1"))
                .isInstanceOf(NovuRejectedException.class)
                .hasMessage("Novu trigger VERIFY_EMAIL failed with status 400: "
                        + "Payload validation failed: expiresInHours: must be string");
    }

    @Test
    void trigger_throwsRetryableError_whenNovuIsRateLimiting() {
        when(triggerBuilder.call()).thenThrow(novu(429, "{\"message\":\"Too many requests\"}"));

        assertThatThrownBy(() -> client.trigger("VERIFY_EMAIL", "7", null, Map.of(), "event-1"))
                .isInstanceOf(NovuRequestException.class)
                .isNotInstanceOf(NovuRejectedException.class);
    }

    @Test
    void upsertSubscriber_throwsRejectedWithRawBody_whenBodyIsNotJson() {
        when(createBuilder.call()).thenThrow(novu(401, "Unauthorized"));

        assertThatThrownBy(() -> client.upsertSubscriber(
                new UserEvent("e1", "UserCreated", "42", "Jane", "Doe", "jane@example.com", null)))
                .isInstanceOf(NovuRejectedException.class)
                .hasMessage("Novu upsert subscriber failed with status 401: Unauthorized");
    }

    private static APIException novu(int code) {
        return novu(code, "");
    }

    @SuppressWarnings("unchecked")
    private static APIException novu(int code, String body) {
        return new APIException("novu error", code, body.getBytes(), mock(HttpResponse.class), null);
    }
}
