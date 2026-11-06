package com.yowyob.fleet.infrastructure.config;

import com.yowyob.fleet.infrastructure.messaging.EventCodec;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.reactive.ReactiveKafkaProducerTemplate;
import org.springframework.kafka.support.serializer.JsonSerializer;
import reactor.kafka.sender.SenderOptions;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class KafkaConfig {

    @Value("${spring.kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Bean
    public ReactiveKafkaProducerTemplate<String, Object> reactiveKafkaProducerTemplate() {
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);

        // Versioned events: the shared EventCodec mapper (ISO-8601 dates) and no Java class name in a
        // __TypeId__ header. Consumers route on the event-type / event-version headers instead.
        JsonSerializer<Object> valueSerializer = new JsonSerializer<>(EventCodec.objectMapper());
        valueSerializer.setAddTypeInfo(false);

        SenderOptions<String, Object> senderOptions = SenderOptions.<String, Object>create(props)
                .withKeySerializer(new StringSerializer())
                .withValueSerializer(valueSerializer);

        return new ReactiveKafkaProducerTemplate<>(senderOptions);
    }
}
