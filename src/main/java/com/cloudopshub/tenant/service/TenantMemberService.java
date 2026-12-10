package com.cloudopshub.tenant.service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.cloudopshub.identity.service.PlatformUserService;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TenantMemberService {

	private final TenantMemberMapper tenantMemberMapper;
	private final PlatformUserService platformUserService;

	public TenantMemberService(TenantMemberMapper tenantMemberMapper, PlatformUserService platformUserService) {
		this.tenantMemberMapper = tenantMemberMapper;
		this.platformUserService = platformUserService;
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

	public void requireTenantAdmin(long tenantId, long callerUserId) {
		if (findMember(tenantId, callerUserId).map(TenantMember::getRole).orElse(null) != TenantRole.ADMIN) {
			throw new TenantAdminRequiredException();
		}
	}

	@Transactional
	public AddedMember addExistingUser(long tenantId, long callerUserId, String username) {
		requireTenantAdmin(tenantId, callerUserId);
		var target = platformUserService.findByUsername(username).orElseThrow(TargetPlatformUserNotFoundException::new);
		TenantMember member = addMember(tenantId, target.userId(), TenantRole.MEMBER);
		return new AddedMember(target.username(), member.getRole());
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

	public record AddedMember(String username, TenantRole role) {
	}
}
