package com.cloudopshub.cloudaccount.mapper;

import java.util.List;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cloudopshub.cloudaccount.entity.CloudAccount;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CloudAccountMapper extends BaseMapper<CloudAccount> {
	@Select("""
			<script>
			SELECT id, tenant_id AS tenantId, provider, external_account_id AS externalAccountId,
			       display_name AS displayName, created_at AS createdAt, updated_at AS updatedAt
			FROM cloud_account
			WHERE tenant_id = #{tenantId}
			<if test="beforeId != null">
			  AND id &lt; #{beforeId}
			</if>
			ORDER BY id DESC
			LIMIT #{rowLimit}
			</script>
			""")
	List<CloudAccount> selectTenantPage(@Param("tenantId") long tenantId, @Param("beforeId") Long beforeId,
			@Param("rowLimit") int rowLimit);
}
