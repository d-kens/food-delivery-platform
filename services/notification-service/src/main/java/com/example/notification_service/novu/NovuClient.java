package com.example.notification_service.novu;

import co.novu.Novu;
import co.novu.models.components.CreateSubscriberRequestDto;
import co.novu.models.components.SubscriberPayloadDto;
import co.novu.models.components.TriggerEventRequestDto;
import co.novu.models.components.TriggerEventRequestDtoTo2;
import co.novu.models.errors.NovuException;
import com.example.notification_service.user.UserEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class NovuClient {

    private final Novu novu;
    private final JsonMapper jsonMapper;

    public void upsertSubscriber(UserEvent user) {
        var request = CreateSubscriberRequestDto.builder()
                .subscriberId(user.userId())
                .firstName(user.firstName())
                .lastName(user.lastName())
                .email(user.email())
                .phone(user.phone())
                .build();

        try {
            novu.subscribers().create()
                    .failIfExists(false)
                    .body(request)
                    .call();
        } catch (NovuException e) {
            throw wrap("upsert subscriber", e);
        }
    }

    public void deleteSubscriber(String subscriberId) {
        try {
            novu.subscribers().delete(subscriberId);
        } catch (NovuException e) {
            if (e.code() != 404) {
                throw wrap("delete subscriber", e);
            }
            log.info("Subscriber {} already deleted", subscriberId);
        }
    }

    public void trigger(String workflowId, String subscriberId, String email, Map<String, Object> payload, String transactionId) {
        var to = email == null
                ? TriggerEventRequestDtoTo2.of(subscriberId)
                : TriggerEventRequestDtoTo2.of(SubscriberPayloadDto.builder().subscriberId(subscriberId).email(email).build());

        var request = TriggerEventRequestDto.builder()
                .workflowId(workflowId)
                .to(to)
                .payload(payload)
                .transactionId(transactionId)
                .build();

        try {
            novu.trigger()
                    .idempotencyKey(transactionId)
                    .body(request)
                    .call();
        } catch (NovuException e) {
            throw wrap("trigger " + workflowId, e);
        }
    }

    private NovuRequestException wrap(String operation, NovuException e) {
        return NovuRequestException.of(operation, e.code(), reason(e));
    }

    private String reason(NovuException e) {
        var body = e.bodyAsString().orElse("");
        try {
            var message = jsonMapper.readTree(body).path("message");
            if (message.isString() && !message.asString().isBlank()) {
                return message.asString();
            }
        } catch (JacksonException ignored) {
        }
        return body.isBlank() ? "no response body" : body;
    }
}
