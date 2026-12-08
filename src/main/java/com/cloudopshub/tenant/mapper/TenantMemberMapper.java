package com.cloudopshub.tenant.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.entity.TenantMember;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
