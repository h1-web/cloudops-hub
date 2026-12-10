package com.cloudopshub.common.web;

import java.util.regex.Pattern;

public final class ApiQueryParameters {
	private static final Pattern POSITIVE_ID = Pattern.compile("[1-9][0-9]{0,18}");
	private static final Pattern ASCII_DIGITS = Pattern.compile("[0-9]+");
	private static final int DEFAULT_LIMIT = 20;
	private static final int MAX_LIMIT = 100;

	private ApiQueryParameters() {
	}

	/** Returns null for an absent or invalid ID. */
	public static Long parseId(String value) {
		if (value == null || !POSITIVE_ID.matcher(value).matches()) {
			return null;
		}
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			return null;
		}
	}

	/** Applies the default for an absent limit and returns zero for invalid input. */
	public static int parseLimit(String value) {
		if (value == null) {
			return DEFAULT_LIMIT;
		}
		if (!ASCII_DIGITS.matcher(value).matches()) {
			return 0;
		}
		try {
			int limit = Integer.parseInt(value);
			return limit >= 1 && limit <= MAX_LIMIT ? limit : 0;
		} catch (NumberFormatException exception) {
			return 0;
		}
	}
}
