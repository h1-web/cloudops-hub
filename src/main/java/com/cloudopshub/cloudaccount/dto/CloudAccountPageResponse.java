package com.cloudopshub.cloudaccount.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

public record CloudAccountPageResponse(List<CloudAccountResponse> items,
		@JsonInclude(JsonInclude.Include.ALWAYS) String nextCursor) {
}
