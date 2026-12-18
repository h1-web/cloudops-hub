package com.cloudopshub.audit.service;

import java.sql.PreparedStatement;
import java.sql.Types;

import com.cloudopshub.audit.entity.AuditEvent;
import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.ActorType;
import com.cloudopshub.audit.entity.AuditEvent.FailureReason;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;
import com.cloudopshub.audit.entity.AuditLog;
import com.cloudopshub.audit.mapper.AuditLogMapper;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditLogWriterTest {
	private final AuditLogMapper mapper = mock(AuditLogMapper.class);
	private final AuditLogWriter writer = new AuditLogWriter(mapper);

	@Test
	void userAndSystemEventsUseTheirApprovedFields() {
		var retry = AuditEvent.syncJobRetried(11, 22, 33, 44, 1);
		var interrupted = AuditEvent.syncExecutionInterrupted(11, 22, 44, 2);
		var userRow = new AuditLog(11, ActorType.USER, 33L, Action.SYNC_JOB_RETRIED, TargetType.SYNC_JOB,
				22, Outcome.SUCCEEDED, null, 44L, 1);
		var systemRow = new AuditLog(11, ActorType.SYSTEM, null, Action.SYNC_EXECUTION_INTERRUPTED, TargetType.SYNC_JOB,
				22, Outcome.FAILED, FailureReason.SYNC_EXECUTION_INTERRUPTED, 44L, 2);
		when(mapper.insert(userRow)).thenReturn(1);
		when(mapper.insert(systemRow)).thenReturn(1);

		writer.append(retry);
		writer.append(interrupted);

		verify(mapper).insert(userRow);
		verify(mapper).insert(systemRow);
	}

	@Test
	void rejectsActorAndRequesterInconsistencies() {
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.CLOUD_ACCOUNT_REGISTERED, null, 22, null, 0, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.SYNC_EXECUTION_SUCCEEDED, 33L, 22, 44L, 1, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.SYNC_JOB_CREATED, 33L, 22, 44L, 0, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.SYNC_JOB_RETRIED, 33L, 22, null, 1, null));
	}

	@Test
	void rejectsInvalidNumbersAndReasons() {
		assertThatIllegalArgumentException().isThrownBy(() ->
				AuditEvent.syncJobRetried(11, 22, 33, 44, 0));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.CLOUD_ACCOUNT_REGISTERED, 33L, 22, null, 1, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				AuditEvent.syncExecutionFailed(11, 22, 44, 1, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				AuditEvent.syncExecutionFailed(11, 22, 44, 1, FailureReason.SYNC_EXECUTION_INTERRUPTED));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.SYNC_EXECUTION_INTERRUPTED, null, 22, 44L, 1, FailureReason.CLOUD_READ_FAILED));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.SYNC_EXECUTION_SUCCEEDED, null, 22, 44L, 1, FailureReason.CLOUD_READ_FAILED));
	}

	@Test
	void tenantEventsUseTheirApprovedFields() {
		var created = AuditEvent.tenantCreated(11, 33);
		var added = AuditEvent.tenantMemberAdded(11, 33, 55);
		var createdRow = new AuditLog(11, ActorType.USER, 33L, Action.TENANT_CREATED, TargetType.TENANT,
				11, Outcome.SUCCEEDED, null, null, 0);
		var addedRow = new AuditLog(11, ActorType.USER, 33L, Action.TENANT_MEMBER_ADDED, TargetType.TENANT_MEMBER,
				55, Outcome.SUCCEEDED, null, null, 0);
		when(mapper.insert(createdRow)).thenReturn(1);
		when(mapper.insert(addedRow)).thenReturn(1);

		writer.append(created);
		writer.append(added);

		verify(mapper).insert(createdRow);
		verify(mapper).insert(addedRow);
	}

	@Test
	void rejectsTenantEventsWithInvalidActorOrShape() {
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.TENANT_CREATED, null, 11, null, 0, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.TENANT_MEMBER_ADDED, 33L, 55, null, 1, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				new AuditEvent(11, Action.TENANT_MEMBER_ADDED, 33L, 55, 77L, 0, null));
		assertThatIllegalArgumentException().isThrownBy(() ->
				AuditEvent.tenantCreated(0, 33));
		assertThatIllegalArgumentException().isThrownBy(() ->
				AuditEvent.tenantMemberAdded(11, 33, 0));
	}

	@ParameterizedTest
	@EnumSource(value = FailureReason.class, mode = EnumSource.Mode.EXCLUDE, names = "SYNC_EXECUTION_INTERRUPTED")
	void allowsOnlyPublicReasonsForFailedExecution(FailureReason reason) {
		var row = AuditLog.from(AuditEvent.syncExecutionFailed(11, 22, 44, 1, reason));
		assertThat(row.action()).isEqualTo(Action.SYNC_EXECUTION_FAILED);
		assertThat(row.outcome()).isEqualTo(Outcome.FAILED);
		assertThat(row.reasonCode()).isEqualTo(reason);
	}

	@Test
	void reportsInsertFailureWithOriginalCause() {
		var event = AuditEvent.cloudAccountRegistered(11, 33, 22);
		var cause = new DuplicateKeyException("audit fixture");
		when(mapper.insert(AuditLog.from(event))).thenThrow(cause);
		assertThatThrownBy(() -> writer.append(event)).isInstanceOf(AuditWriteException.class).hasCause(cause);
	}

	@Test
	void rejectsAnInsertThatDoesNotAppendOneRow() {
		assertThatThrownBy(() -> writer.append(AuditEvent.syncJobCreated(11, 22, 44)))
				.isInstanceOf(AuditWriteException.class).hasCauseInstanceOf(IllegalStateException.class);
	}

	@Test
	void mapperBindsEnumNamesAndNullableIdsWithoutADatabase() throws Exception {
		var config = new Configuration();
		config.addMapper(AuditLogMapper.class);
		var statement = config.getMappedStatement(AuditLogMapper.class.getName() + ".insert");
		var row = AuditLog.from(AuditEvent.syncExecutionInterrupted(11, 22, 44, 1));
		var sql = statement.getBoundSql(row);
		var prepared = mock(PreparedStatement.class);

		config.newParameterHandler(statement, row, sql).setParameters(prepared);

		assertThat(sql.getSql()).contains("UTC_TIMESTAMP(6)");
		verify(prepared).setLong(1, 11L);
		verify(prepared).setString(2, "SYSTEM");
		verify(prepared).setNull(3, Types.BIGINT);
		verify(prepared).setString(4, "SYNC_EXECUTION_INTERRUPTED");
		verify(prepared).setString(5, "SYNC_JOB");
		verify(prepared).setLong(6, 22L);
		verify(prepared).setString(7, "FAILED");
		verify(prepared).setObject(8, "SYNC_EXECUTION_INTERRUPTED", Types.VARCHAR);
		verify(prepared).setLong(9, 44L);
		verify(prepared).setInt(10, 1);
	}
}
