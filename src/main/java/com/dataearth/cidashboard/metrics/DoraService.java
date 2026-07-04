package com.dataearth.cidashboard.metrics;

import java.time.Duration;
import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.dataearth.cidashboard.persistence.CiEventRepository;
import com.dataearth.cidashboard.persistence.DoraSnapshotRepository;

@Service
public class DoraService {

	private static final Logger log = LoggerFactory.getLogger(DoraService.class);

	private final CiEventRepository eventRepository;
	private final DoraSnapshotRepository snapshotRepository;
	private final DoraCalculator calculator;

	public DoraService(CiEventRepository eventRepository,
			DoraSnapshotRepository snapshotRepository,
			DoraCalculator calculator) {
		this.eventRepository = eventRepository;
		this.snapshotRepository = snapshotRepository;
		this.calculator = calculator;
	}

	public DoraMetrics compute(int windowDays) {
		Instant to = Instant.now();
		Instant from = to.minus(Duration.ofDays(windowDays));
		return calculator.compute(eventRepository.findSince(from), from, to, windowDays);
	}

	@Scheduled(cron = "0 */15 * * * *")
	void snapshot() {
		for (int windowDays : new int[] {7, 30}) {
			try {
				snapshotRepository.insert(compute(windowDays));
			} catch (RuntimeException e) {
				log.warn("DORA snapshot for {}d window failed", windowDays, e);
			}
		}
		log.debug("DORA snapshots stored");
	}
}
