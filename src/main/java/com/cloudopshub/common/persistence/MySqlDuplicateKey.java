package com.cloudopshub.common.persistence;

import java.sql.SQLException;
import java.util.regex.Pattern;

import org.springframework.dao.DuplicateKeyException;

public final class MySqlDuplicateKey {
	private static final int DUPLICATE_ENTRY = 1062;
	private static final Pattern REPORTED_KEY = Pattern.compile("'([^']+)'\\s*$");

	private MySqlDuplicateKey() {
	}

	public static boolean matches(DuplicateKeyException exception, String constraint) {
		if (!(exception.getMostSpecificCause() instanceof SQLException cause)
				|| cause.getErrorCode() != DUPLICATE_ENTRY || cause.getMessage() == null) {
			return false;
		}
		var key = REPORTED_KEY.matcher(cause.getMessage());
		return key.find() && (key.group(1).equals(constraint) || key.group(1).endsWith("." + constraint));
	}
}
