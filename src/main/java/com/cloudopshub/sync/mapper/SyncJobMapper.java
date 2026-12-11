package com.cloudopshub.sync.mapper;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SyncJobMapper {
	@Insert("""
			INSERT INTO sync_job (tenant_id, cloud_account_id, requested_by_user_id, idempotency_key, status, created_at)
			VALUES (#{tenantId}, #{cloudAccountId}, #{userId}, #{key}, 'PENDING', UTC_TIMESTAMP(6))
			""")
	void insertPending(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId,
			@Param("userId") long userId, @Param("key") String key);

	// A locking read sees the committed winner even when authorization established an earlier MySQL snapshot.
	@Select("""
			SELECT id, tenant_id AS tenantId, cloud_account_id AS cloudAccountId, requested_by_user_id AS requestedByUserId,
			       status, created_at AS createdAt
			FROM sync_job
			WHERE tenant_id = #{tenantId} AND cloud_account_id = #{cloudAccountId}
			  AND requested_by_user_id = #{userId} AND idempotency_key = #{key}
			FOR SHARE
			""")
	SyncJobRow selectByRequestForShare(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId,
			@Param("userId") long userId, @Param("key") String key);

	record SyncJobRow(long id, long tenantId, long cloudAccountId, long requestedByUserId, String status,
			LocalDateTime createdAt) {
	}
}
