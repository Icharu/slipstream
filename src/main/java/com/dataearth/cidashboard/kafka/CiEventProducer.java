package com.dataearth.cidashboard.kafka;

import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;

import com.dataearth.cidashboard.config.CiDashboardProperties;
import com.dataearth.cidashboard.event.CiEvent;

@Component
public class CiEventProducer {

	private static final Logger log = LoggerFactory.getLogger(CiEventProducer.class);

	private final KafkaTemplate<String, CiEvent> kafkaTemplate;
	private final String topic;

	public CiEventProducer(KafkaTemplate<String, CiEvent> kafkaTemplate, CiDashboardProperties props) {
		this.kafkaTemplate = kafkaTemplate;
		this.topic = props.topics().events();
	}

	public CompletableFuture<SendResult<String, CiEvent>> send(CiEvent event) {
		return kafkaTemplate.send(topic, event.partitionKey(), event)
				.whenComplete((result, ex) -> {
					if (ex != null) {
						log.error("Failed to produce event {} ({})", event.eventId(), event.eventType(), ex);
					} else {
						log.debug("Produced event {} to {}-{}", event.eventId(),
								result.getRecordMetadata().topic(), result.getRecordMetadata().partition());
					}
				});
	}
}
