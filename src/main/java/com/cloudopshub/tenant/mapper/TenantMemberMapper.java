package com.cloudopshub.tenant.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.cloudopshub.tenant.entity.TenantMember;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface TenantMemberMapper extends BaseMapper<TenantMember> {

	default TenantMember selectByTenantAndUser(long tenantId, long userId) {
		return selectOne(Wrappers.<TenantMember>lambdaQuery()
				.eq(TenantMember::getTenantId, tenantId)
				.eq(TenantMember::getUserId, userId));
	}
}
