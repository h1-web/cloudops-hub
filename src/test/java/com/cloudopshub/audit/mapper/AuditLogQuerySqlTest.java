package com.cloudopshub.audit.mapper;

import java.util.Map;

import org.apache.ibatis.mapping.ParameterMapping;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AuditLogQuerySqlTest {
	@Test
	void keepsTenantAndPaginationParametersBoundForBothQueryShapes() {
		var configuration = new Configuration();
		configuration.addMapper(AuditLogMapper.class);
		var query = configuration.getMappedStatement(AuditLogMapper.class.getName() + ".selectTenantPage");
		var first = query.getBoundSql(Map.of("tenantId", 11L, "rowLimit", 21));
		var next = query.getBoundSql(Map.of("tenantId", 11L, "beforeId", Long.MAX_VALUE, "rowLimit", 21));

		assertThat(first.getSql().replaceAll("\\s+", " ")).contains("WHERE tenant_id = ? ORDER BY id DESC LIMIT ?")
				.doesNotContain("COUNT(", "id <");
		assertThat(first.getParameterMappings()).extracting(ParameterMapping::getProperty)
				.containsExactly("tenantId", "rowLimit");
		assertThat(next.getSql().replaceAll("\\s+", " ")).contains("WHERE tenant_id = ? AND id < ? ORDER BY id DESC LIMIT ?")
				.doesNotContain("9223372036854775807");
		assertThat(next.getParameterMappings()).extracting(ParameterMapping::getProperty)
				.containsExactly("tenantId", "beforeId", "rowLimit");
	}
}
