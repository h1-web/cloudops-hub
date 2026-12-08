package com.cloudopshub.tenant.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record CreateTenantRequest(
		@NotBlank @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*") String code,
		@NotBlank @CodePointLength(max = 128) String displayName) {

	private static final java.util.regex.Pattern EDGE_WHITESPACE = java.util.regex.Pattern.compile(
			"\\A\\s+|\\s+\\z", java.util.regex.Pattern.UNICODE_CHARACTER_CLASS);

	public CreateTenantRequest {
		code = stripWhitespace(code);
		displayName = stripWhitespace(displayName);
	}

	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static CreateTenantRequest fromJson(JsonNode input) {
		return new CreateTenantRequest(input.path("code").stringValue(), input.path("displayName").stringValue());
	}

	private static String stripWhitespace(String value) {
		return value == null ? null : EDGE_WHITESPACE.matcher(value).replaceAll("");
	}
}
