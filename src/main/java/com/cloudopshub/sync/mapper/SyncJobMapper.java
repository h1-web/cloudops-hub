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
			UPDATE sync_job SET status = 'RUNNING', started_at = UTC_TIMESTAMP(6),
			       execution_number = execution_number + 1,
			       execution_expires_at = TIMESTAMPADD(SECOND, #{leaseSeconds}, UTC_TIMESTAMP(6))
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'PENDING'
			""")
	int claim(@Param("tenantId") long tenantId, @Param("id") long id, @Param("leaseSeconds") int leaseSeconds);

	@Select("""
			SELECT cloud_account_id AS cloudAccountId, requested_by_user_id AS requestedByUserId,
			       execution_number AS executionNumber
			FROM sync_job WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			""")
	ClaimedJob findClaimed(@Param("tenantId") long tenantId, @Param("id") long id);

	// Lock first so the terminal UPDATE's UTC_TIMESTAMP is evaluated after any lock wait.
	@Select("""
			SELECT id FROM sync_job WHERE tenant_id = #{tenantId} AND id = #{id}
			  AND status = 'RUNNING' AND execution_number = #{number}
			FOR UPDATE
			""")
	Long lockRunningExecution(@Param("tenantId") long tenantId, @Param("id") long id, @Param("number") int number);

	@Update("""
			UPDATE sync_job SET status = 'SUCCEEDED', finished_at = UTC_TIMESTAMP(6), resource_count = #{resourceCount},
			       execution_expires_at = NULL
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			  AND execution_number = #{number} AND execution_expires_at > UTC_TIMESTAMP(6)
			""")
	int succeed(@Param("tenantId") long tenantId, @Param("id") long id, @Param("number") int number,
			@Param("resourceCount") int resourceCount);

	@Update("""
			UPDATE sync_job SET status = 'FAILED', finished_at = UTC_TIMESTAMP(6), failure_code = #{failureCode},
			       resource_count = #{resourceCount,jdbcType=INTEGER}, execution_expires_at = NULL
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			  AND execution_number = #{number} AND execution_expires_at > UTC_TIMESTAMP(6)
			""")
	int fail(@Param("tenantId") long tenantId, @Param("id") long id, @Param("number") int number,
			@Param("failureCode") String failureCode, @Param("resourceCount") Integer resourceCount);

	@Select("""
			SELECT tenant_id AS tenantId, id, execution_number AS executionNumber, requested_by_user_id AS requestedByUserId
			FROM sync_job
			WHERE status = 'RUNNING' AND execution_expires_at <= UTC_TIMESTAMP(6)
			ORDER BY execution_expires_at, id LIMIT #{limit}
			""")
	List<ExpiredJob> findExpired(@Param("limit") int limit);

	@Update("""
			UPDATE sync_job SET status = 'FAILED', finished_at = UTC_TIMESTAMP(6),
			       failure_code = #{failureCode}, execution_expires_at = NULL
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'RUNNING'
			  AND execution_number = #{number} AND execution_expires_at <= UTC_TIMESTAMP(6)
			""")
	int expire(@Param("tenantId") long tenantId, @Param("id") long id, @Param("number") int number,
			@Param("failureCode") String failureCode);

	@Update("""
			<script>
			UPDATE sync_job SET status = 'PENDING', started_at = NULL, finished_at = NULL,
			       resource_count = NULL, failure_code = NULL, execution_expires_at = NULL
			WHERE tenant_id = #{tenantId} AND id = #{id} AND status = 'FAILED'
			  AND execution_number = #{number} AND execution_number &lt; #{maxExecutions}
			  AND failure_code IN <foreach collection="failureCodes" item="code" open="(" separator="," close=")">#{code}</foreach>
			</script>
			""")
	int requeue(@Param("tenantId") long tenantId, @Param("id") long id, @Param("number") int number,
			@Param("maxExecutions") int maxExecutions, @Param("failureCodes") List<String> failureCodes);

	@Select("SELECT requested_by_user_id FROM sync_job WHERE tenant_id = #{tenantId} AND id = #{id}")
	long findRequesterUserId(@Param("tenantId") long tenantId, @Param("id") long id);

	@Select("SELECT EXISTS(SELECT 1 FROM sync_job WHERE tenant_id = #{tenantId} AND id = #{id})")
	boolean existsInTenant(@Param("tenantId") long tenantId, @Param("id") long id);

	@Select("""
			SELECT id, tenant_id AS tenantId, cloud_account_id AS cloudAccountId, requested_by_user_id AS requestedByUserId,
			       status, created_at AS createdAt, started_at AS startedAt, finished_at AS finishedAt,
			       resource_count AS resourceCount, failure_code AS failureCode, execution_number AS executionNumber
			FROM sync_job WHERE tenant_id = #{tenantId} ORDER BY id DESC LIMIT #{limit}
			""")
	List<SyncJobResultRow> listRecent(@Param("tenantId") long tenantId, @Param("limit") int limit);

	record PendingJob(long tenantId, long id) {
	}

	record ExpiredJob(long tenantId, long id, int executionNumber, long requestedByUserId) {
	}

	record ClaimedJob(long cloudAccountId, long requestedByUserId, int executionNumber) {
	}

	record SyncJobRow(long id, long tenantId, long cloudAccountId, long requestedByUserId, String status,
			LocalDateTime createdAt) {
	}

	record SyncJobResultRow(long id, long tenantId, long cloudAccountId, long requestedByUserId, String status,
			LocalDateTime createdAt, LocalDateTime startedAt, LocalDateTime finishedAt, Integer resourceCount,
			String failureCode, int executionNumber) {
	}
}
