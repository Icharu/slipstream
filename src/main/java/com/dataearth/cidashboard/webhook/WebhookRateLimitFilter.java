package com.dataearth.cidashboard.webhook;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.dataearth.cidashboard.config.CiDashboardProperties;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class WebhookRateLimitFilter extends OncePerRequestFilter {

	private static final long IDLE_EVICTION_NANOS = 5L * 60 * 1_000_000_000;

	private final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();
	private final int capacity;
	private final double refillPerSecond;

	public WebhookRateLimitFilter(CiDashboardProperties props) {
		this.capacity = props.webhooks().rateLimit().capacity();
		this.refillPerSecond = props.webhooks().rateLimit().refillPerSecond();
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !request.getRequestURI().startsWith("/webhooks/");
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		TokenBucket bucket = buckets.computeIfAbsent(clientIp(request),
				ip -> new TokenBucket(capacity));
		if (!bucket.tryConsume(capacity, refillPerSecond)) {
			response.setStatus(429);
			response.setHeader("Retry-After", "1");
			response.setContentType("application/json");
			response.getWriter().write("{\"error\":\"rate limit exceeded\"}");
			return;
		}
		filterChain.doFilter(request, response);
	}

	private static String clientIp(HttpServletRequest request) {
		return request.getRemoteAddr();
	}

	@Scheduled(fixedDelay = 60_000)
	void evictIdleBuckets() {
		long now = System.nanoTime();
		buckets.entrySet().removeIf(entry -> now - entry.getValue().lastRefillNanos > IDLE_EVICTION_NANOS);
	}

	private static final class TokenBucket {
		private double tokens;
		private volatile long lastRefillNanos;

		private TokenBucket(int initialTokens) {
			this.tokens = initialTokens;
			this.lastRefillNanos = System.nanoTime();
		}

		synchronized boolean tryConsume(int capacity, double refillPerSecond) {
			long now = System.nanoTime();
			double elapsedSeconds = (now - lastRefillNanos) / 1_000_000_000d;
			tokens = Math.min(capacity, tokens + elapsedSeconds * refillPerSecond);
			lastRefillNanos = now;
			if (tokens < 1d) {
				return false;
			}
			tokens -= 1d;
			return true;
		}
	}
}
