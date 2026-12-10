package com.cloudopshub.cloudaccount.adapter;

public class CloudInstanceReadException extends RuntimeException {
	private final Reason reason;

	public CloudInstanceReadException(Reason reason, String message) {
		super(message);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

	public enum Reason {
		MOCK_FAILURE, UNSUPPORTED_PROVIDER
	}
}
