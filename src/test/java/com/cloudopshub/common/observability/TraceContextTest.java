package com.cloudopshub.common.observability;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TraceContextTest {

	@AfterEach
	void clear() {
		org.slf4j.MDC.clear();
	}

	@Test
	void openingAScopeSetsATraceIdAndClosingItRemovesIt() {
		assertThat(TraceContext.currentTraceId()).isNull();

		try (var scope = TraceContext.openScope()) {
			assertThat(scope.traceId()).matches("[0-9a-f]{16}");
			assertThat(TraceContext.currentTraceId()).isEqualTo(scope.traceId());
		}

		assertThat(TraceContext.currentTraceId()).isNull();
	}

	@Test
	void nestedScopesRestoreTheOuterTraceId() {
		try (var outer = TraceContext.openScope()) {
			try (var inner = TraceContext.openScope()) {
				assertThat(TraceContext.currentTraceId()).isEqualTo(inner.traceId())
						.isNotEqualTo(outer.traceId());
			}
			assertThat(TraceContext.currentTraceId()).isEqualTo(outer.traceId());
		}
		assertThat(TraceContext.currentTraceId()).isNull();
	}

	@Test
	void closingAScopeTwiceIsHarmless() {
		var scope = TraceContext.openScope();
		scope.close();
		scope.close();

		assertThat(TraceContext.currentTraceId()).isNull();
	}
}
