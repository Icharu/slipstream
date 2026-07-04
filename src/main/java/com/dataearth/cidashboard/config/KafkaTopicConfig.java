package com.dataearth.cidashboard.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {

	@Bean
	NewTopic ciEventsTopic(CiDashboardProperties props) {
		return TopicBuilder.name(props.topics().events())
				.partitions(3)
				.replicas(1)
				.build();
	}

	@Bean
	NewTopic ciEventsDeadLetterTopic(CiDashboardProperties props) {
		return TopicBuilder.name(props.topics().deadLetter())
				.partitions(3)
				.replicas(1)
				.build();
	}
}
