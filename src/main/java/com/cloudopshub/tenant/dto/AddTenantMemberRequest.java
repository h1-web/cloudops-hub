package com.cloudopshub.tenant.dto;

import com.cloudopshub.identity.service.PlatformUserService;
import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.NotBlank;
import org.hibernate.validator.constraints.CodePointLength;
import tools.jackson.databind.JsonNode;

public record AddTenantMemberRequest(@NotBlank @CodePointLength(max = 64) String username) {
	public AddTenantMemberRequest {
		username = PlatformUserService.normalizeUsername(username);
	}

	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static AddTenantMemberRequest fromJson(JsonNode input) {
		return new AddTenantMemberRequest(input.path("username").stringValue());
	}
}
