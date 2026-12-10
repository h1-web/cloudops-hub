package com.cloudopshub.cloudaccount.dto;

import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record RegisterCloudAccountRequest(
		@NotBlank @Pattern(regexp = CloudAccountService.MOCK_PROVIDER) String provider,
		@NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{1,128}") String externalAccountId,
		@NotBlank @CodePointLength(max = 128) String displayName) {
	private static final java.util.regex.Pattern EDGE_WHITESPACE = java.util.regex.Pattern.compile(
			"\\A\\s+|\\s+\\z", java.util.regex.Pattern.UNICODE_CHARACTER_CLASS);

	public RegisterCloudAccountRequest {
		externalAccountId = stripWhitespace(externalAccountId);
		displayName = stripWhitespace(displayName);
	}

	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static RegisterCloudAccountRequest fromJson(JsonNode input) {
		return new RegisterCloudAccountRequest(input.path("provider").stringValue(),
				input.path("externalAccountId").stringValue(), input.path("displayName").stringValue());
	}

	private static String stripWhitespace(String value) {
		return value == null ? null : EDGE_WHITESPACE.matcher(value).replaceAll("");
	}
}
