package com.example.notification_service.kafka;

import com.example.notification_service.novu.NovuRejectedException;
import com.example.notification_service.novu.NovuRequestException;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.util.backoff.BackOffExecution;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaErrorHandlerConfigTest {

    private KafkaOperations<Object, Object> template;
    private DefaultErrorHandler handler;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        template = mock(KafkaOperations.class);
        when(template.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(null));
        handler = new KafkaErrorHandlerConfig().kafkaErrorHandler(template, JsonMapper.builder().build());
    }

    private boolean failOnce(Throwable cause) {
        return failOnce("notifications", cause);
    }

    private boolean failOnce(String topic, Throwable cause) {
        var record = new ConsumerRecord<Object, Object>(topic, 0, 0L, "u1", "{}");
        return handler.handleOne(new ListenerExecutionFailedException("listener failed", cause),
                record, mock(Consumer.class), mock(MessageListenerContainer.class));
    }

    @Test
    void invalidMessage_isDeadLetteredWithoutRetry() {
        assertThat(failOnce(new InvalidMessageException("Notification is missing type"))).isTrue();
        verify(template).send(argThat((ProducerRecord<Object, Object> r) -> r.topic().equals("notifications.DLT")));
    }

    @Test
    void userEvent_isDeadLetteredToUserEventsDlt() {
        assertThat(failOnce("user-events", new InvalidMessageException("User event is missing userId"))).isTrue();
        verify(template).send(argThat((ProducerRecord<Object, Object> r) -> r.topic().equals("user-events.DLT")));
    }

    @Test
    void malformedJson_isDeadLetteredWithoutRetry() {
        assertThat(failOnce(new StreamReadException(null, "bad json"))).isTrue();
        verify(template).send(argThat((ProducerRecord<Object, Object> r) -> r.topic().equals("notifications.DLT")));
    }

    @Test
    void retryableNovuErrors_areRetried() {
        assertThat(failOnce(new NovuRequestException("Novu trigger X failed with status 503: down"))).isFalse();
        verify(template, never()).send(any(ProducerRecord.class));
    }

    @Test
    void rejectedNovuRequests_areDeadLetteredWithoutRetry() {
        assertThat(failOnce(new NovuRejectedException("Novu trigger X failed with status 400: bad payload"))).isTrue();
        verify(template).send(argThat((ProducerRecord<Object, Object> r) -> r.topic().equals("notifications.DLT")));
    }

    @Test
    void describe_includesTypeEventIdAndKey() {
        var mapper = JsonMapper.builder().build();
        var notification = new ConsumerRecord<Object, Object>("notifications", 1, 7L, "u1",
                "{\"eventId\":\"e1\",\"type\":\"VERIFY_EMAIL\",\"recipientId\":\"u1\"}");
        var userEvent = new ConsumerRecord<Object, Object>("user-events", 0, 3L, "u1",
                "{\"eventId\":\"e2\",\"eventType\":\"UserCreated\"}");
        var malformed = new ConsumerRecord<Object, Object>("notifications", 0, 0L, "u1", "not json");

        assertThat(KafkaErrorHandlerConfig.describe(notification, mapper))
                .isEqualTo("notifications-1@7 VERIFY_EMAIL eventId=e1 key=u1");
        assertThat(KafkaErrorHandlerConfig.describe(userEvent, mapper))
                .isEqualTo("user-events-0@3 UserCreated eventId=e2 key=u1");
        assertThat(KafkaErrorHandlerConfig.describe(malformed, mapper))
                .isEqualTo("notifications-0@0 key=u1");
    }

    @Test
    void retryBackOff_doublesWithJitterThenStops() {
        BackOffExecution execution = KafkaErrorHandlerConfig.retryBackOff().start();

        assertThat(execution.nextBackOff()).isBetween(1_000L, 1_500L);
        assertThat(execution.nextBackOff()).isBetween(1_000L, 3_000L);
        assertThat(execution.nextBackOff()).isBetween(2_000L, 6_000L);
        assertThat(execution.nextBackOff()).isBetween(4_000L, 12_000L);
        assertThat(execution.nextBackOff()).isEqualTo(BackOffExecution.STOP);
    }
}
