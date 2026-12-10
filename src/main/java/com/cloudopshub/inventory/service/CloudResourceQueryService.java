package com.cloudopshub.inventory.service;

import java.util.List;

import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import com.cloudopshub.inventory.mapper.CloudResourceMapper.ResourceRow;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.springframework.stereotype.Service;

@Service
public class CloudResourceQueryService {
	private final TenantMemberService members;
	private final CloudAccountService accounts;
	private final CloudResourceMapper mapper;

	public CloudResourceQueryService(TenantMemberService members, CloudAccountService accounts, CloudResourceMapper mapper) {
		this.members = members;
		this.accounts = accounts;
		this.mapper = mapper;
	}

	public ResourcePage list(long tenantId, long callerId, Long cloudAccountId, String region, String status,
			Long beforeId, int limit) {
		members.requireMemberRole(tenantId, callerId);
		if (cloudAccountId != null) {
			accounts.findAccountReference(tenantId, cloudAccountId).orElseThrow(CloudAccountNotFoundException::new);
		}
		List<ResourceRow> rows = mapper.selectTenantPage(tenantId, cloudAccountId, region, status, beforeId, limit + 1);
		if (rows.size() <= limit) {
			return new ResourcePage(rows, null);
		}
		return new ResourcePage(rows.subList(0, limit), rows.get(limit - 1).resourceId());
	}

	public record ResourcePage(List<ResourceRow> items, Long nextId) {
	}
}
