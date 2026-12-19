package com.cloudopshub.cloudaccount.adapter;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.common.observability.SyncMetrics;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class HttpCloudInstanceReaderTest {
	private static final Instant OBSERVED_AT = Instant.parse("2026-12-14T02:10:00Z");
	private static final AccountReference ACCOUNT = new AccountReference("HTTP", "acct-http-a");
	private static final String PATH = "/accounts/acct-http-a/instances";

	private WireMockServer server;
	private CloudInstanceReader reader;
	private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
	private final SyncMetrics metrics = new SyncMetrics(registry);

	@BeforeEach
	void start() {
		server = new WireMockServer(WireMockConfiguration.options().dynamicPort());
		server.start();
		reader = HttpCloudInstanceReader.forTesting("http://127.0.0.1:" + server.port(),
				Clock.fixed(OBSERVED_AT, ZoneOffset.UTC), 2, 1000, metrics);
	}

	@AfterEach
	void stop() {
		server.stop();
	}

	private void stubJson(int status, String body) {
		server.stubFor(get(urlEqualTo(PATH)).willReturn(aResponse().withStatus(status)
				.withHeader("Content-Type", "application/json").withBody(body)));
	}

	@Test
	void readsSnapshotsFromTheProviderEndpoint() {
		stubJson(200, """
				[
				  {"id":"vm-001","name":"HTTP-网关","region":"http-cn-north","status":"RUNNING"},
				  {"id":"vm-002","name":"HTTP-批处理","region":"http-cn-south","status":"STOPPED"}
				]
				""");

		List<VmInstanceSnapshot> snapshots = reader.readVmInstances(ACCOUNT);

		assertThat(snapshots).containsExactly(
				new VmInstanceSnapshot("vm-001", "HTTP-网关", "http-cn-north", Status.RUNNING, OBSERVED_AT),
				new VmInstanceSnapshot("vm-002", "HTTP-批处理", "http-cn-south", Status.STOPPED, OBSERVED_AT));
		server.verify(1, getRequestedFor(urlEqualTo(PATH)));
	}

	@Test
	void retriesTransientFailuresThenSucceeds() {
		server.stubFor(get(urlEqualTo(PATH))
				.inScenario("retry-then-success")
				.whenScenarioStateIs("Started")
				.willReturn(aResponse().withStatus(503)).willSetStateTo("Recovered"));
		server.stubFor(get(urlEqualTo(PATH))
				.inScenario("retry-then-success")
				.whenScenarioStateIs("Recovered")
				.willReturn(aResponse().withStatus(200).withHeader("Content-Type", "application/json")
						.withBody("""
								[{"id":"vm-001","name":"恢复","region":"http-cn-north","status":"RUNNING"}]
								""")));

		List<VmInstanceSnapshot> snapshots = reader.readVmInstances(ACCOUNT);

		assertThat(snapshots).singleElement()
				.extracting(VmInstanceSnapshot::displayName).isEqualTo("恢复");
		server.verify(2, getRequestedFor(urlEqualTo(PATH)));
	}

	@Test
	void exhaustsRetriesOnPersistentServerErrors() {
		stubJson(500, "{}");

		assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.HTTP_READ_FAILED));
		server.verify(2, getRequestedFor(urlEqualTo(PATH)));
	}

	@Test
	void doesNotRetryClientErrors() {
		stubJson(404, "{}");

		assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.HTTP_READ_FAILED));
		server.verify(1, getRequestedFor(urlEqualTo(PATH)));
	}

	@Test
	void rejectsMalformedResponses() {
		stubJson(200, "{\"not\":\"an array\"}");

		assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	@Test
	void rejectsInvalidSnapshotFields() {
		stubJson(200, """
				[{"id":"bad id","name":"x","region":"http-cn-north","status":"RUNNING"}]
				""");

		assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.INVALID_RESPONSE));
	}

	@Test
	void reportsTimeoutsAsHttpReadFailures() {
		server.stubFor(get(urlEqualTo(PATH)).willReturn(aResponse().withFixedDelay(2_000)
				.withStatus(200).withBody("[]")));

		assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.HTTP_READ_FAILED));
	}

	@Test
	void eventuallyOpensTheCircuitBreakerAndStopsCallingTheProvider() {
		stubJson(500, "{}");
		for (int i = 0; i < 5; i++) {
			assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
					.isInstanceOfSatisfying(CloudInstanceReadException.class,
							error -> assertThat(error.reason()).isEqualTo(Reason.HTTP_READ_FAILED));
		}
		server.verify(10, getRequestedFor(urlEqualTo(PATH))); // 5 calls x 2 attempts each

		assertThatThrownBy(() -> reader.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.HTTP_READ_FAILED));
		server.verify(10, getRequestedFor(urlEqualTo(PATH))); // circuit open: no new provider call
	}

	@Test
	void failsFastWhenTheProviderBaseUrlIsNotConfigured() {
		CloudInstanceReader unconfigured = new HttpCloudInstanceReader("", Clock.fixed(OBSERVED_AT, ZoneOffset.UTC),
				java.net.http.HttpClient.newHttpClient(), java.time.Duration.ofMillis(1000), 2, 50, metrics);

		assertThatThrownBy(() -> unconfigured.readVmInstances(ACCOUNT))
				.isInstanceOfSatisfying(CloudInstanceReadException.class,
						error -> assertThat(error.reason()).isEqualTo(Reason.HTTP_READ_FAILED));
	}
}
