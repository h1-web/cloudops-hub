package com.cloudopshub.cloudaccount.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.entity.CloudAccount;
import com.cloudopshub.cloudaccount.mapper.CloudAccountMapper;
import com.cloudopshub.common.persistence.MySqlDuplicateKey;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CloudAccountService {
	public static final String MOCK_PROVIDER = "MOCK";
	public static final Set<String> PROVIDERS = Set.of("MOCK", "HTTP");

	private final CloudAccountMapper mapper;
	private final TenantMemberService tenantMemberService;
	private final AuditLogWriter audit;

	public CloudAccountService(CloudAccountMapper mapper, TenantMemberService tenantMemberService, AuditLogWriter audit) {
		this.mapper = mapper;
		this.tenantMemberService = tenantMemberService;
		this.audit = audit;
	}

	@Transactional
	public CloudAccount registerMockAccount(long tenantId, long callerId, String externalAccountId, String displayName) {
		return registerAccount(tenantId, callerId, MOCK_PROVIDER, externalAccountId, displayName);
	}

	@Transactional
	public CloudAccount registerAccount(long tenantId, long callerId, String provider, String externalAccountId,
			String displayName) {
		if (provider == null || !PROVIDERS.contains(provider)) {
			throw new IllegalArgumentException("Unsupported cloud provider: " + provider);
		}
		tenantMemberService.requireTenantAdmin(tenantId, callerId);
		LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
		CloudAccount account = new CloudAccount();
		account.setTenantId(tenantId);
		account.setProvider(provider);
		account.setExternalAccountId(externalAccountId);
		account.setDisplayName(displayName);
		account.setCreatedAt(now);
		account.setUpdatedAt(now);
		try {
			if (mapper.insert(account) != 1 || account.getId() == null) {
				throw new IllegalStateException("Cloud account insert did not return an ID");
			}
		} catch (DuplicateKeyException exception) {
			if (MySqlDuplicateKey.matches(exception, "uk_cloud_account_tenant_provider_external")) {
				throw new CloudAccountAlreadyExistsException(exception);
			}
			throw exception;
		}
		audit.append(AuditEvent.cloudAccountRegistered(tenantId, callerId, account.getId()));
		return account;
	}

	public AccountPage list(long tenantId, long callerId, Long beforeId, int limit) {
		tenantMemberService.requireMemberRole(tenantId, callerId);
		List<CloudAccount> rows = mapper.selectTenantPage(tenantId, beforeId, limit + 1);
		if (rows.size() <= limit) {
			return new AccountPage(rows, null);
		}
		return new AccountPage(rows.subList(0, limit), rows.get(limit - 1).getId());
	}

	/** Finds the adapter input by tenant and account ID after the caller has authorized the operation. */
	public Optional<AccountReference> findAccountReference(long tenantId, long cloudAccountId) {
		CloudAccount account = mapper.selectOne(Wrappers.<CloudAccount>lambdaQuery()
				.select(CloudAccount::getProvider, CloudAccount::getExternalAccountId)
				.eq(CloudAccount::getTenantId, tenantId)
				.eq(CloudAccount::getId, cloudAccountId));
		return Optional.ofNullable(account)
				.map(row -> new AccountReference(row.getProvider(), row.getExternalAccountId()));
	}

	public record AccountPage(List<CloudAccount> items, Long nextId) {
	}
}
