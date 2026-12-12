package com.cloudopshub.sync.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import tools.jackson.databind.JsonNode;

public record RetrySyncJobRequest(int executionNumber) {
	@JsonCreator(mode = JsonCreator.Mode.DELEGATING)
	public static RetrySyncJobRequest fromJson(JsonNode input) {
		var number = input.path("executionNumber");
		return new RetrySyncJobRequest(number.isIntegralNumber() && number.canConvertToInt() ? number.intValue() : 0);
	}
}
