package com.dataearth.cidashboard.state;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import com.dataearth.cidashboard.config.CiDashboardProperties;
import com.dataearth.cidashboard.event.CiEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

@Service
public class PipelineStateService {

	private static final Logger log = LoggerFactory.getLogger(PipelineStateService.class);
	private static final String KEY_PREFIX = "pipeline:";

	private final StringRedisTemplate redis;
	private final ObjectMapper objectMapper;
	private final CiDashboardProperties props;

	public PipelineStateService(StringRedisTemplate redis, ObjectMapper objectMapper,
			CiDashboardProperties props) {
		this.redis = redis;
		this.objectMapper = objectMapper;
		this.props = props;
	}

	public PipelineState upsert(CiEvent event) {
		PipelineState state = PipelineState.from(event);
		try {
			redis.opsForValue().set(
					KEY_PREFIX + event.repo() + ":" + event.branch(),
					objectMapper.writeValueAsString(state),
					props.redis().liveStateTtl());
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("Unserializable pipeline state", e);
		}
		return state;
	}

	public List<PipelineState> findAll() {
		List<PipelineState> states = new ArrayList<>();
		ScanOptions options = ScanOptions.scanOptions().match(KEY_PREFIX + "*").count(200).build();
		try (Cursor<String> cursor = redis.scan(options)) {
			while (cursor.hasNext()) {
				String json = redis.opsForValue().get(cursor.next());
				if (json == null) {
					continue;
				}
				try {
					states.add(objectMapper.readValue(json, PipelineState.class));
				} catch (JsonProcessingException e) {
					log.warn("Skipping unreadable pipeline state entry", e);
				}
			}
		}
		states.sort(Comparator.comparing(PipelineState::updatedAt).reversed());
		return states;
	}
}
