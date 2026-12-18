package com.cloudopshub.audit.mapper;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import com.cloudopshub.audit.entity.AuditEvent.Action;
import com.cloudopshub.audit.entity.AuditEvent.Outcome;
import com.cloudopshub.audit.entity.AuditEvent.TargetType;
import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuditLogQuerySqlTest {
	private static final LocalDateTime FROM = LocalDateTime.parse("2026-12-12T00:00:00");
	private static final LocalDateTime TO = LocalDateTime.parse("2026-12-13T00:00:00");

	private final Configuration configuration = new Configuration();
	private final org.apache.ibatis.mapping.MappedStatement query = mappedStatement();

	private Map<String, Object> bindings(Object... pairs) {
		Map<String, Object> values = new HashMap<>();
		for (int i = 0; i < pairs.length; i += 2) {
			values.put((String) pairs[i], pairs[i + 1]);
		}
		return values;
	}

	private org.apache.ibatis.mapping.MappedStatement mappedStatement() {
		configuration.addMapper(AuditLogMapper.class);
		return configuration.getMappedStatement(AuditLogMapper.class.getName() + ".selectTenantPage");
	}

	private static String sql(org.apache.ibatis.mapping.MappedStatement query, Map<String, Object> params) {
		return query.getBoundSql(params).getSql().replaceAll("\\s+", " ");
	}

	private static java.util.List<String> params(org.apache.ibatis.mapping.MappedStatement query, Map<String, Object> params) {
		return query.getBoundSql(params).getParameterMappings().stream().map(ParameterMapping::getProperty).toList();
	}

	@Test
	void keepsTenantAndPaginationParametersBoundForBothQueryShapes() {
		var first = bindings("tenantId", 11L, "rowLimit", 21);
		var next = bindings("tenantId", 11L, "beforeId", Long.MAX_VALUE, "rowLimit", 21);

		assertThat(sql(query, first)).contains("WHERE tenant_id = ? ORDER BY id DESC LIMIT ?")
				.doesNotContain("COUNT(", "id <");
		assertThat(params(query, first)).containsExactly("tenantId", "rowLimit");
		assertThat(sql(query, next)).contains("WHERE tenant_id = ? AND id < ? ORDER BY id DESC LIMIT ?")
				.doesNotContain("9223372036854775807");
		assertThat(params(query, next)).containsExactly("tenantId", "beforeId", "rowLimit");
	}

	@Test
	void addsActionOutcomeAndTargetTypeFiltersInParameterOrder() {
		var params = bindings("tenantId", 11L, "action", Action.SYNC_JOB_RETRIED, "outcome", Outcome.SUCCEEDED,
				"targetType", TargetType.SYNC_JOB, "rowLimit", 21);

		String sql = sql(query, params);

		assertThat(sql).contains("AND action = ? AND outcome = ? AND target_type = ?");
		assertThat(params(query, params)).containsExactly("tenantId", "action", "outcome", "targetType", "rowLimit");
		assertThat(sql).contains("ORDER BY id DESC LIMIT ?");
	}

	@Test
	void addsOccurredAtRangeFiltersAndCursorTogether() {
		var params = bindings("tenantId", 11L, "occurredFrom", FROM, "occurredTo", TO, "beforeId", 900L,
				"rowLimit", 21);

		String sql = sql(query, params);

		assertThat(sql).contains("AND occurred_at >= ? AND occurred_at <= ? AND id < ?");
		assertThat(params(query, params)).containsExactly(
				"tenantId", "occurredFrom", "occurredTo", "beforeId", "rowLimit");
		assertThat(sql).doesNotContain("900");
	}

	@Test
	void omitsEveryFilterWhenNotSupplied() {
		var params = bindings("tenantId", 11L, "rowLimit", 21);
		String where = sql(query, params);
		int start = where.indexOf("FROM audit_log");
		int end = where.indexOf("ORDER BY id DESC");
		String predicate = where.substring(start, end);

		assertThat(predicate).contains("tenant_id = ?")
				.doesNotContain("action =", "outcome =", "target_type =", "occurred_at", "id <");
	}
}
