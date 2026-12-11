package com.cloudopshub.sync.mapper;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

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

	// Only the internal dispatcher discovers work across tenants. All job operations below use its tenant key.
	@Select("""
			SELECT tenant_id AS tenantId, id FROM sync_job WHERE status = 'PENDING' ORDER BY id LIMIT #{limit}
			""")
	List<PendingJob> findPending(@Param("limit") int limit);

	@Update("""
			UPDATE sync_job SET status = 'RUNNING', started_at = UTC_TIMESTAMP(6)
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'PENDING'
			""")
	int claim(@Param("tenantId") long tenantId, @Param("id") long id);

	@Select("""
			SELECT id, tenant_id AS tenantId, cloud_account_id AS cloudAccountId, requested_by_user_id AS requestedByUserId,
			       status, created_at AS createdAt
			FROM sync_job WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			""")
	SyncJobRow findClaimed(@Param("tenantId") long tenantId, @Param("id") long id);

	@Update("""
			UPDATE sync_job SET status = 'SUCCEEDED', finished_at = UTC_TIMESTAMP(6), resource_count = #{resourceCount}
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			""")
	int succeed(@Param("tenantId") long tenantId, @Param("id") long id, @Param("resourceCount") int resourceCount);

	@Update("""
			UPDATE sync_job SET status = 'FAILED', finished_at = UTC_TIMESTAMP(6), failure_code = #{failureCode},
			       resource_count = #{resourceCount,jdbcType=INTEGER}
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			""")
	int fail(@Param("tenantId") long tenantId, @Param("id") long id, @Param("failureCode") String failureCode,
			@Param("resourceCount") Integer resourceCount);

	@Select("""
			SELECT id, tenant_id AS tenantId, cloud_account_id AS cloudAccountId, requested_by_user_id AS requestedByUserId,
			       status, created_at AS createdAt, started_at AS startedAt, finished_at AS finishedAt,
			       resource_count AS resourceCount, failure_code AS failureCode
			FROM sync_job WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit}
			""")
	List<SyncJobResultRow> listRecent(@Param("tenantId") long tenantId, @Param("limit") int limit);

	record PendingJob(long tenantId, long id) {
	}

	record SyncJobRow(long id, long tenantId, long cloudAccountId, long requestedByUserId, String status,
			LocalDateTime createdAt) {
	}

	record SyncJobResultRow(long id, long tenantId, long cloudAccountId, long requestedByUserId, String status,
			LocalDateTime createdAt, LocalDateTime startedAt, LocalDateTime finishedAt, Integer resourceCount,
			String failureCode) {
	}
}
