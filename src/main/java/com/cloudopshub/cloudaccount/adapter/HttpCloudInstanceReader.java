package com.cloudopshub.cloudaccount.adapter;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.common.observability.SyncMetrics;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Reads VM snapshots from an HTTP cloud provider endpoint:
 * {@code GET {baseUrl}/accounts/{externalAccountId}/instances} returns a JSON array of
 * {@code {"id","name","region","status","observedAt"}} objects.
 */
@Component
public class HttpCloudInstanceReader implements CloudInstanceReader {
	public static final String PROVIDER = "HTTP";
	private static final Pattern REGION = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
	private static final Pattern EXTERNAL_ID = Pattern.compile("[A-Za-z0-9._-]{1,128}");
	private static final Set<String> STATUSES = Set.of("RUNNING", "STOPPED", "UNKNOWN");

	private final String baseUrl;
	private final Clock clock;
	private final HttpClient client;
	private final Duration readTimeout;
	private final Retry retry;
	private final CircuitBreaker breaker;
	private final SyncMetrics metrics;
	private final ObjectMapper json = new ObjectMapper();

	@Autowired
	public HttpCloudInstanceReader(
			@Value("${cloudops.cloud.http.base-url:}") String baseUrl,
			@Value("${cloudops.cloud.http.connect-timeout-ms:1000}") long connectTimeoutMs,
			@Value("${cloudops.cloud.http.read-timeout-ms:2000}") long readTimeoutMs,
			@Value("${cloudops.cloud.http.max-attempts:3}") int maxAttempts,
			@Value("${cloudops.cloud.http.failure-rate-threshold:50}") int failureRateThreshold,
			SyncMetrics metrics) {
		this(baseUrl, Clock.systemUTC(), HttpClient.newBuilder()
				.connectTimeout(Duration.ofMillis(connectTimeoutMs)).build(),
				Duration.ofMillis(readTimeoutMs), maxAttempts, failureRateThreshold, metrics);
	}

	HttpCloudInstanceReader(String baseUrl, Clock clock, HttpClient client, Duration readTimeout, int maxAttempts,
			int failureRateThreshold, SyncMetrics metrics) {
		this.baseUrl = baseUrl == null ? "" : baseUrl;
		this.clock = clock;
		this.client = client;
		this.readTimeout = readTimeout;
		this.metrics = metrics;
		this.retry = Retry.of("cloud-http-read", RetryConfig.custom()
				.maxAttempts(Math.max(1, maxAttempts))
				.waitDuration(Duration.ofMillis(50))
				.retryExceptions(TransientHttpFailure.class)
				.build());
		this.breaker = CircuitBreaker.of("cloud-http-read", CircuitBreakerConfig.custom()
				.failureRateThreshold(Math.max(1, failureRateThreshold))
				.slidingWindowSize(10)
				.minimumNumberOfCalls(5)
				.build());
	}

	static HttpCloudInstanceReader forTesting(String baseUrl, Clock clock, int maxAttempts, long readTimeoutMs,
			SyncMetrics metrics) {
		return new HttpCloudInstanceReader(baseUrl, clock, HttpClient.newBuilder()
				.connectTimeout(Duration.ofMillis(1000)).build(), Duration.ofMillis(readTimeoutMs), maxAttempts, 50,
				metrics);
	}

	@Override
	public List<VmInstanceSnapshot> readVmInstances(AccountReference account) {
		if (!PROVIDER.equals(account.provider())) {
			throw new CloudInstanceReadException(Reason.UNSUPPORTED_PROVIDER, "Cloud provider is not supported");
		}
		if (baseUrl.isBlank()) {
			throw new CloudInstanceReadException(Reason.HTTP_READ_FAILED, "HTTP cloud provider base URL is not configured");
		}
		long startedAt = System.nanoTime();
		var decorated = CircuitBreaker.decorateSupplier(breaker,
				Retry.decorateSupplier(retry, () -> fetch(account)));
		try {
			var snapshots = decorated.get();
			recordMetrics("ok", startedAt);
			return snapshots;
		} catch (CloudInstanceReadException exception) {
			recordMetrics("failed", startedAt);
			throw exception;
		} catch (RuntimeException exception) {
			recordMetrics("failed", startedAt);
			throw new CloudInstanceReadException(Reason.HTTP_READ_FAILED,
					"HTTP cloud provider read failed", exception);
		}
	}

	private void recordMetrics(String outcome, long startedAt) {
		if (metrics != null) {
			metrics.cloudHttpRead(outcome, Duration.ofNanos(System.nanoTime() - startedAt));
		}
	}

	private List<VmInstanceSnapshot> fetch(AccountReference account) {
		URI uri = URI.create(baseUrl + "/accounts/" + account.externalAccountId() + "/instances");
		HttpRequest request = HttpRequest.newBuilder(uri).timeout(readTimeout)
				.header("Accept", "application/json").GET().build();
		HttpResponse<String> response;
		try {
			response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new CloudInstanceReadException(Reason.HTTP_READ_FAILED, "HTTP cloud provider read interrupted", exception);
		} catch (java.io.IOException exception) {
			throw new TransientHttpFailure("HTTP cloud provider read failed", exception);
		}
		if (response.statusCode() >= 500) {
			throw new TransientHttpFailure("HTTP cloud provider returned " + response.statusCode(), null);
		}
		if (response.statusCode() != 200) {
			throw new CloudInstanceReadException(Reason.HTTP_READ_FAILED,
					"HTTP cloud provider returned " + response.statusCode());
		}
		return parse(response.body());
	}

	private List<VmInstanceSnapshot> parse(String body) {
		JsonNode payload;
		try {
			payload = json.readTree(body);
		} catch (RuntimeException exception) {
			throw new CloudInstanceReadException(Reason.INVALID_RESPONSE, "HTTP cloud provider returned invalid JSON", exception);
		}
		if (payload == null || !payload.isArray()) {
			throw new CloudInstanceReadException(Reason.INVALID_RESPONSE, "HTTP cloud provider response is not an array");
		}
		Instant observedAt = clock.instant();
		List<VmInstanceSnapshot> snapshots = new ArrayList<>();
		for (JsonNode item : payload) {
			snapshots.add(snapshot(item, observedAt));
		}
		return snapshots;
	}

	private static VmInstanceSnapshot snapshot(JsonNode item, Instant observedAt) {
		if (item == null || !item.isObject()) {
			throw new CloudInstanceReadException(Reason.INVALID_RESPONSE, "HTTP cloud provider item is not an object");
		}
		String id = text(item, "id");
		String name = text(item, "name");
		String region = text(item, "region");
		String status = text(item, "status");
		if (id == null || !EXTERNAL_ID.matcher(id).matches()
				|| name == null || name.isBlank() || name.codePointCount(0, name.length()) > 128
				|| region == null || region.length() > 64 || !REGION.matcher(region).matches()
				|| status == null || !STATUSES.contains(status)) {
			throw new CloudInstanceReadException(Reason.INVALID_RESPONSE, "HTTP cloud provider item is invalid");
		}
		return new VmInstanceSnapshot(id, name, region, Status.valueOf(status), observedAt);
	}

	private static String text(JsonNode item, String field) {
		JsonNode value = item.path(field);
		if (!value.isString()) {
			return null;
		}
		String text = value.stringValue();
		return text.isBlank() ? null : text.strip();
	}

	private static final class TransientHttpFailure extends RuntimeException {
		private TransientHttpFailure(String message, Throwable cause) {
			super(message, cause);
		}
	}
}
