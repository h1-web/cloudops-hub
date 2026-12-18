package com.cloudopshub.tenant.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
import com.cloudopshub.tenant.entity.TenantRole;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface TenantMemberMapper extends BaseMapper<TenantMember> {

	@Select("""
			SELECT t.id, t.code, t.display_name AS displayName
			FROM tenant_member m
			JOIN tenant t ON t.id = m.tenant_id
			WHERE m.user_id = #{userId}
			ORDER BY t.id ASC
			""")
	List<Tenant> selectTenantsByUser(@Param("userId") long userId);

	default TenantMember selectByTenantAndUser(long tenantId, long userId) {
		return selectOne(Wrappers.<TenantMember>lambdaQuery()
				.eq(TenantMember::getTenantId, tenantId)
				.eq(TenantMember::getUserId, userId));
	}

	// Lock the caller's membership before validating ADMIN so a concurrent demotion cannot
	// authorize a write that the stale role should no longer allow.
	@Select("""
			SELECT id, tenant_id AS tenantId, user_id AS userId, role
			FROM tenant_member WHERE tenant_id = #{tenantId} AND user_id = #{userId}
			FOR UPDATE
			""")
	TenantMember selectByTenantAndUserForUpdate(@Param("tenantId") long tenantId, @Param("userId") long userId);

	// Lock every admin row of the tenant in a stable order so concurrent demotions/removals
	// serialize on the same rows and the last-admin count is evaluated under lock.
	@Select("""
			SELECT id FROM tenant_member
			WHERE tenant_id = #{tenantId} AND role = 'ADMIN'
			ORDER BY id
			FOR UPDATE
			""")
	List<Long> lockTenantAdminIds(@Param("tenantId") long tenantId);

	@Select("""
			SELECT COUNT(*) FROM tenant_member
			WHERE tenant_id = #{tenantId} AND role = 'ADMIN' AND user_id <> #{excludedUserId}
			""")
	long countOtherAdmins(@Param("tenantId") long tenantId, @Param("excludedUserId") long excludedUserId);

	@Update("""
			UPDATE tenant_member SET role = #{role}
			WHERE tenant_id = #{tenantId} AND user_id = #{userId}
			""")
	int updateRole(@Param("tenantId") long tenantId, @Param("userId") long userId, @Param("role") TenantRole role);

	@Delete("""
			DELETE FROM tenant_member WHERE tenant_id = #{tenantId} AND user_id = #{userId}
			""")
	int deleteByTenantAndUser(@Param("tenantId") long tenantId, @Param("userId") long userId);
}
