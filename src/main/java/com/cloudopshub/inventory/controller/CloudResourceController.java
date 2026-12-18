package com.cloudopshub.inventory.controller;

import java.util.Set;
import java.util.regex.Pattern;

import com.cloudopshub.common.web.ApiErrorResponse;
import com.cloudopshub.common.web.ApiResponses;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.inventory.dto.CloudResourceListRequest;
import com.cloudopshub.inventory.dto.CloudResourcePageResponse;
import com.cloudopshub.inventory.service.CloudResourceQueryService;
import com.cloudopshub.tenant.service.TenantMembershipRequiredException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.cloudopshub.common.web.ApiQueryParameters.parseId;
import static com.cloudopshub.common.web.ApiQueryParameters.parseLimit;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/resources")
public class CloudResourceController {
	private static final Pattern REGION = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
	private static final Set<String> RESOURCE_STATUSES = Set.of("RUNNING", "STOPPED", "UNKNOWN");
	private final CloudResourceQueryService resources;

	public CloudResourceController(CloudResourceQueryService resources) {
		this.resources = resources;
	}

	@GetMapping
	public ResponseEntity<?> list(@PathVariable("tenantId") String tenantId,
			@ModelAttribute CloudResourceListRequest query, Authentication authentication) {
		var caller = PlatformUserDetails.authenticatedUser(authentication).orElse(null);
		if (caller == null) {
			return error(HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "需要已认证的调用方身份");
		}
		Long tenant = parseId(tenantId);
		if (tenant == null) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_TENANT_ID", "租户 ID 必须是有效的正整数");
		}

		Long account = parseId(query.cloudAccountId());
		Long cursor = parseId(query.beforeId());
		int pageSize = parseLimit(query.limit());
		String region = query.region();
		String status = query.status();
		if (pageSize == 0 || (query.cloudAccountId() != null && account == null) || (query.beforeId() != null && cursor == null)
				|| (region != null && (region.length() > 64 || !REGION.matcher(region).matches()))
				|| (status != null && !RESOURCE_STATUSES.contains(status))) {
			return error(HttpStatus.BAD_REQUEST, "INVALID_QUERY_PARAMETERS", "资源筛选或分页参数无效");
		}

		var page = resources.list(tenant, caller.userId(), account, region, status, cursor, pageSize);
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(CloudResourcePageResponse.from(page));
	}

	@ExceptionHandler(TenantMembershipRequiredException.class)
	ResponseEntity<ApiErrorResponse> membershipRequired() {
		return error(HttpStatus.FORBIDDEN, "TENANT_MEMBERSHIP_REQUIRED", "无权访问目标租户");
	}

	@ExceptionHandler(CloudAccountNotFoundException.class)
	ResponseEntity<ApiErrorResponse> accountNotFound() {
		return error(HttpStatus.NOT_FOUND, "CLOUD_ACCOUNT_NOT_FOUND", "云账号不存在");
	}

	private static ResponseEntity<ApiErrorResponse> error(HttpStatus status, String code, String message) {
		return ApiResponses.error(status, code, message);
	}

}
