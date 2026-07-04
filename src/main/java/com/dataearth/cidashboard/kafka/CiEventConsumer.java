package com.dataearth.cidashboard.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.dataearth.cidashboard.config.CiDashboardProperties;
import com.dataearth.cidashboard.event.CiEvent;
import com.dataearth.cidashboard.persistence.CiEventRepository;
import com.dataearth.cidashboard.sse.SseBroadcaster;
import com.dataearth.cidashboard.state.PipelineState;
import com.dataearth.cidashboard.state.PipelineStateService;

@Component
public class CiEventConsumer {

	private static final Logger log = LoggerFactory.getLogger(CiEventConsumer.class);

	private final StringRedisTemplate redis;
	private final CiEventRepository repository;
	private final PipelineStateService stateService;
	private final SseBroadcaster broadcaster;
	private final CiDashboardProperties props;

	public CiEventConsumer(StringRedisTemplate redis, CiEventRepository repository,
			PipelineStateService stateService, SseBroadcaster broadcaster,
			CiDashboardProperties props) {
		this.redis = redis;
		this.repository = repository;
		this.stateService = stateService;
		this.broadcaster = broadcaster;
		this.props = props;
	}

	@KafkaListener(topics = "${ci-dashboard.topics.events}",
			containerFactory = "ciEventListenerContainerFactory")
	public void onEvent(CiEvent event) {
		if (event == null) {
			return;
		}
		String dedupeKey = "dedupe:" + event.deliveryId() + ":" + event.eventType().json();
		Boolean firstDelivery = redis.opsForValue()
				.setIfAbsent(dedupeKey, event.eventId().toString(), props.redis().dedupeTtl());
		if (!Boolean.TRUE.equals(firstDelivery)) {
			log.info("Skipping duplicate delivery {} ({})", event.deliveryId(), event.eventType());
			return;
		}
		try {
			boolean inserted = repository.insert(event);
			PipelineState state = stateService.upsert(event);
			broadcaster.publish(event, state);
			log.info("Processed {} {} for {}:{} (persisted={})",
					event.provider(), event.eventType(), event.repo(), event.branch(), inserted);
		} catch (RuntimeException e) {
			redis.delete(dedupeKey);
			throw e;
		}
	}
}
