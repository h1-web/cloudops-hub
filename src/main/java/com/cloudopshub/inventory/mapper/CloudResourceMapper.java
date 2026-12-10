package com.cloudopshub.inventory.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CloudResourceMapper {
	// Assign last_seen_at last so all comparisons use the original observation time.
	@Insert("""
			INSERT INTO cloud_resource (tenant_id, cloud_account_id, resource_type, region, external_resource_id,
			                            display_name, status, last_seen_at, created_at, updated_at)
			VALUES (#{tenantId}, #{cloudAccountId}, #{resourceType}, #{region}, #{externalResourceId},
			        #{displayName,jdbcType=VARCHAR}, #{status}, #{observedAt}, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)) AS incoming
			ON DUPLICATE KEY UPDATE
			    display_name = IF(incoming.last_seen_at > cloud_resource.last_seen_at, incoming.display_name,
			                      cloud_resource.display_name),
			    status = IF(incoming.last_seen_at > cloud_resource.last_seen_at, incoming.status, cloud_resource.status),
			    updated_at = IF(incoming.last_seen_at > cloud_resource.last_seen_at, incoming.updated_at,
			                    cloud_resource.updated_at),
			    last_seen_at = GREATEST(cloud_resource.last_seen_at, incoming.last_seen_at)
			""")
	void upsertObservation(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId,
			@Param("resourceType") String resourceType, @Param("region") String region,
			@Param("externalResourceId") String externalResourceId, @Param("displayName") String displayName,
			@Param("status") String status, @Param("observedAt") LocalDateTime observedAt);

	@Select("""
			<script>
			SELECT r.tenant_id AS tenantId, r.id AS resourceId, r.cloud_account_id AS cloudAccountId,
			       a.display_name AS accountDisplayName, r.resource_type AS resourceType,
			       r.external_resource_id AS externalResourceId, r.display_name AS displayName,
			       r.region, r.status, r.last_seen_at AS lastSeenAt
			FROM cloud_resource r
			JOIN cloud_account a ON a.tenant_id = r.tenant_id AND a.id = r.cloud_account_id
			WHERE r.tenant_id = #{tenantId}
			<if test="cloudAccountId != null">
			  AND r.cloud_account_id = #{cloudAccountId}
			</if>
			<if test="region != null">
			  AND r.region = #{region}
			</if>
			<if test="status != null">
			  AND r.status = #{status}
			</if>
			<if test="beforeId != null">
			  AND r.id &lt; #{beforeId}
			</if>
			ORDER BY r.id DESC
			LIMIT #{rowLimit}
			</script>
			""")
	List<ResourceRow> selectTenantPage(@Param("tenantId") long tenantId, @Param("cloudAccountId") Long cloudAccountId,
			@Param("region") String region, @Param("status") String status, @Param("beforeId") Long beforeId,
			@Param("rowLimit") int rowLimit);

	record ResourceRow(long tenantId, long resourceId, long cloudAccountId, String accountDisplayName, String resourceType,
			String externalResourceId, String displayName, String region, String status, LocalDateTime lastSeenAt) {
	}
}
