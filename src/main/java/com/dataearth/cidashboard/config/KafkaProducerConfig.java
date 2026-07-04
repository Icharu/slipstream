package com.dataearth.cidashboard.config;

import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;

import com.dataearth.cidashboard.event.CiEvent;

@Configuration
public class KafkaProducerConfig {

	@Bean
	ProducerFactory<String, CiEvent> ciEventProducerFactory(KafkaProperties kafkaProperties) {
		return new DefaultKafkaProducerFactory<>(kafkaProperties.buildProducerProperties(null));
	}

	@Bean
	KafkaTemplate<String, CiEvent> ciEventKafkaTemplate(ProducerFactory<String, CiEvent> producerFactory) {
		return new KafkaTemplate<>(producerFactory);
	}
}
