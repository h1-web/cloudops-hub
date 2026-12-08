package com.cloudopshub.tenant.service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

@Service
public class TenantMemberService {

	private final TenantMemberMapper tenantMemberMapper;

	public TenantMemberService(TenantMemberMapper tenantMemberMapper) {
		this.tenantMemberMapper = tenantMemberMapper;
	}

	public List<Tenant> findTenantsForUser(long callerUserId) {
		return tenantMemberMapper.selectTenantsByUser(callerUserId);
	}

	public Optional<TenantMember> findMember(long tenantId, long userId) {
		return Optional.ofNullable(tenantMemberMapper.selectByTenantAndUser(tenantId, userId));
	}

	public TenantRole requireMemberRole(long tenantId, long callerUserId) {
		return findMember(tenantId, callerUserId)
				.orElseThrow(TenantMembershipRequiredException::new)
				.getRole();
	}

	public TenantMember addMember(long tenantId, long userId, TenantRole role) {
		TenantMember member = new TenantMember();
		member.setTenantId(tenantId);
		member.setUserId(userId);
		member.setRole(Objects.requireNonNull(role, "Role is required"));
		try {
			tenantMemberMapper.insert(member);
		} catch (DuplicateKeyException exception) {
			throw new TenantMemberAlreadyExistsException(tenantId, userId, exception);
		}
		return member;
	}
}
