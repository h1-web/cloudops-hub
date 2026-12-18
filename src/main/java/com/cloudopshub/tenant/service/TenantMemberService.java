package com.cloudopshub.tenant.service;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.service.AuditLogWriter;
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
	private final AuditLogWriter audit;

	public TenantMemberService(TenantMemberMapper tenantMemberMapper, PlatformUserService platformUserService,
			AuditLogWriter audit) {
		this.tenantMemberMapper = tenantMemberMapper;
		this.platformUserService = platformUserService;
		this.audit = audit;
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
		audit.append(AuditEvent.tenantMemberAdded(tenantId, callerUserId, member.getId()));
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

	@Transactional
	public ChangedMember changeRole(long tenantId, long callerUserId, long targetUserId, TenantRole role) {
		Objects.requireNonNull(role, "Role is required");
		tenantMemberMapper.lockTenantAdminIds(tenantId);
		requireLockedAdmin(tenantId, callerUserId);
		TenantMember target = lockTargetMember(tenantId, targetUserId);
		if (target == null) {
			throw new TenantMemberNotFoundException();
		}
		if (target.getRole() == role) {
			return ChangedMember.UNCHANGED;
		}
		if (target.getRole() == TenantRole.ADMIN && role != TenantRole.ADMIN) {
			requireAnotherAdminAfterLockingAdmins(tenantId, targetUserId);
		}
		if (tenantMemberMapper.updateRole(tenantId, targetUserId, role) != 1) {
			throw new IllegalStateException("Locked member could not be updated");
		}
		return ChangedMember.ROLE_UPDATED;
	}

	@Transactional
	public RemovedMember removeMember(long tenantId, long callerUserId, long targetUserId) {
		tenantMemberMapper.lockTenantAdminIds(tenantId);
		requireLockedAdmin(tenantId, callerUserId);
		TenantMember target = lockTargetMember(tenantId, targetUserId);
		if (target == null) {
			return RemovedMember.NOT_FOUND;
		}
		if (target.getRole() == TenantRole.ADMIN) {
			requireAnotherAdminAfterLockingAdmins(tenantId, targetUserId);
		}
		if (tenantMemberMapper.deleteByTenantAndUser(tenantId, targetUserId) != 1) {
			throw new IllegalStateException("Locked member could not be removed");
		}
		return RemovedMember.REMOVED;
	}

	/**
	 * Locks the caller's membership row, then verifies the caller is still a tenant admin.
	 * Member-management writes lock the tenant's admin rows first (stable order), so a
	 * concurrent demotion cannot authorize a write with a stale role.
	 */
	private TenantMember requireLockedAdmin(long tenantId, long callerUserId) {
		TenantMember caller = tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, callerUserId);
		if (caller == null || caller.getRole() != TenantRole.ADMIN) {
			throw new TenantAdminRequiredException();
		}
		return caller;
	}

	/** Locks the target membership row; a missing or cross-tenant user is reported as null. */
	private TenantMember lockTargetMember(long tenantId, long targetUserId) {
		return tenantMemberMapper.selectByTenantAndUserForUpdate(tenantId, targetUserId);
	}

	/**
	 * Confirms that an admin other than the target still exists. The caller already holds
	 * locks on the tenant's admin rows (acquired in the caller's transaction), so this
	 * count cannot race with a concurrent demotion/removal.
	 */
	private void requireAnotherAdminAfterLockingAdmins(long tenantId, long excludedUserId) {
		if (tenantMemberMapper.countOtherAdmins(tenantId, excludedUserId) == 0) {
			throw new TenantLastAdminRequiredException();
		}
	}

	public enum ChangedMember {
		ROLE_UPDATED, UNCHANGED
	}

	public enum RemovedMember {
		REMOVED, NOT_FOUND
	}

	public record AddedMember(String username, TenantRole role) {
	}
}
