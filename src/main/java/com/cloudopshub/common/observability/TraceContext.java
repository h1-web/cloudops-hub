package com.cloudopshub.common.observability;

import java.util.UUID;

import org.slf4j.MDC;

/**
 * Propagates a short correlation id for work that is not tied to an HTTP request (for example
 * the background sync scheduler threads). Log lines inside {@link #openScope()} carry the same
 * {@code traceId}; the MDC entry is removed when the scope closes.
 */
public final class TraceContext {
	public static final String MDC_KEY = "traceId";

	private TraceContext() {
	}

	public static String currentTraceId() {
		return MDC.get(MDC_KEY);
	}

	/** Opens a new trace scope with a fresh id; closing it restores the previous MDC value. */
	public static Scope openScope() {
		String previous = MDC.get(MDC_KEY);
		String traceId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
		MDC.put(MDC_KEY, traceId);
		return new Scope(traceId, previous);
	}

	public static final class Scope implements AutoCloseable {
		private final String traceId;
		private final String previous;
		private boolean closed;

		private Scope(String traceId, String previous) {
			this.traceId = traceId;
			this.previous = previous;
		}

		public String traceId() {
			return traceId;
		}

		@Override
		public void close() {
			if (closed) {
				return;
			}
			closed = true;
			if (previous == null) {
				MDC.remove(MDC_KEY);
			} else {
				MDC.put(MDC_KEY, previous);
			}
		}
	}
}
