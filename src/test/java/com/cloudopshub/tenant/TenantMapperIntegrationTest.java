package com.cloudopshub.tenant;

import java.util.UUID;

import com.cloudopshub.tenant.entity.Tenant;
import com.cloudopshub.tenant.mapper.TenantMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@Transactional
class TenantMapperIntegrationTest {

	private final TenantMapper tenantMapper;

	@Autowired
	TenantMapperIntegrationTest(TenantMapper tenantMapper) {
		this.tenantMapper = tenantMapper;
	}

	@Test
	void insertsTenantAndReadsItByGeneratedId() {
		String code = "test-" + UUID.randomUUID();
		String displayName = "CloudOps Test Tenant";
		Tenant tenant = new Tenant();
		tenant.setCode(code);
		tenant.setDisplayName(displayName);

		assertThat(tenantMapper.insert(tenant)).isEqualTo(1);
		assertThat(tenant.getId()).isPositive();

		Tenant stored = tenantMapper.selectById(tenant.getId());
		assertThat(stored).isNotNull();
		assertThat(stored.getId()).isEqualTo(tenant.getId());
		assertThat(stored.getCode()).isEqualTo(code);
		assertThat(stored.getDisplayName()).isEqualTo(displayName);
	}
}
