package com.dataearth.cidashboard.config;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import com.dataearth.cidashboard.event.CiEvent;

@Configuration
public class KafkaConsumerConfig {

	@Bean
	ConsumerFactory<String, CiEvent> ciEventConsumerFactory(KafkaProperties kafkaProperties) {
		return new DefaultKafkaConsumerFactory<>(kafkaProperties.buildConsumerProperties(null));
	}

	@Bean
	DeadLetterPublishingRecoverer deadLetterPublishingRecoverer(KafkaProperties kafkaProperties,
			CiDashboardProperties props) {
		Map<String, Object> producerProps = kafkaProperties.buildProducerProperties(null);

		Map<String, Object> bytesProps = new LinkedHashMap<>(producerProps);
		bytesProps.put("key.serializer", StringSerializer.class);
		bytesProps.put("value.serializer", ByteArraySerializer.class);
		KafkaTemplate<String, byte[]> bytesTemplate =
				new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(bytesProps));

		KafkaTemplate<String, Object> jsonTemplate =
				new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(new LinkedHashMap<>(producerProps)));

		Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
		templates.put(byte[].class, bytesTemplate);
		templates.put(Object.class, jsonTemplate);

		return new DeadLetterPublishingRecoverer(templates,
				(record, ex) -> new org.apache.kafka.common.TopicPartition(props.topics().deadLetter(), -1));
	}

	@Bean
	ConcurrentKafkaListenerContainerFactory<String, CiEvent> ciEventListenerContainerFactory(
			ConsumerFactory<String, CiEvent> consumerFactory,
			DeadLetterPublishingRecoverer recoverer) {
		var factory = new ConcurrentKafkaListenerContainerFactory<String, CiEvent>();
		factory.setConsumerFactory(consumerFactory);
		factory.setCommonErrorHandler(new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2)));
		return factory;
	}
}
