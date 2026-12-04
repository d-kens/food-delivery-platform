package com.example.notification_service.kafka;

import com.example.notification_service.novu.NovuRejectedException;
import com.example.notification_service.novu.NovuRequestException;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.listener.RetryListener;
import org.springframework.kafka.support.KafkaUtils;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;

@Slf4j
@Configuration
public class KafkaErrorHandlerConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaOperations<?, ?> kafkaTemplate, JsonMapper jsonMapper) {
        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(deadLetterTopic(record), -1));

        var handler = new DefaultErrorHandler(recoverer, retryBackOff());
        handler.addNotRetryableExceptions(JacksonException.class, InvalidMessageException.class, NovuRejectedException.class);
        handler.setRetryListeners(loggingListener(jsonMapper));
        return handler;
    }

    private static RetryListener loggingListener(JsonMapper jsonMapper) {
        return new RetryListener() {
            @Override
            public void failedDelivery(ConsumerRecord<?, ?> record, Exception ex, int deliveryAttempt) {
                log.warn("Attempt {} failed for {}: {}", deliveryAttempt, describe(record, jsonMapper), reason(ex));
            }

            @Override
            public void recovered(ConsumerRecord<?, ?> record, Exception ex) {
                var cause = NestedExceptionUtils.getMostSpecificCause(ex);
                if (isExpected(cause)) {
                    log.error("Dead-lettered {} to {}: {}", describe(record, jsonMapper), deadLetterTopic(record), cause.getMessage());
                } else {
                    log.error("Dead-lettered {} to {}", describe(record, jsonMapper), deadLetterTopic(record), ex);
                }
            }
        };
    }

    static String describe(ConsumerRecord<?, ?> record, JsonMapper jsonMapper) {
        var parts = new ArrayList<String>();
        parts.add(KafkaUtils.format(record));
        try {
            var json = jsonMapper.readTree(String.valueOf(record.value()));
            var type = json.has("type") ? json.path("type") : json.path("eventType");
            if (type.isString()) {
                parts.add(type.asString());
            }
            if (json.path("eventId").isString()) {
                parts.add("eventId=" + json.path("eventId").asString());
            }
        } catch (JacksonException ignored) {
        }
        parts.add("key=" + record.key());
        return String.join(" ", parts);
    }

    private static String reason(Exception ex) {
        return NestedExceptionUtils.getMostSpecificCause(ex).getMessage();
    }

    private static boolean isExpected(Throwable cause) {
        return cause instanceof NovuRequestException
                || cause instanceof InvalidMessageException
                || cause instanceof JacksonException;
    }

    private static String deadLetterTopic(ConsumerRecord<?, ?> record) {
        return record.topic() + KafkaTopicConfig.DEAD_LETTER_SUFFIX;
    }

    static BackOff retryBackOff() {
        var backOff = new ExponentialBackOff(1_000, 2.0);
        backOff.setJitter(500);
        backOff.setMaxAttempts(4);
        return backOff;
    }
}
