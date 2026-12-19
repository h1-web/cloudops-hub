package com.cloudopshub;

import com.cloudopshub.audit.mapper.AuditLogMapper;
import com.cloudopshub.cloudaccount.credential.CloudAccountCredentialMapper;
import com.cloudopshub.cloudaccount.mapper.CloudAccountMapper;
import com.cloudopshub.identity.mapper.PlatformUserMapper;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import com.cloudopshub.sync.mapper.SyncJobMapper;
import com.cloudopshub.tenant.mapper.TenantMapper;
import com.cloudopshub.tenant.mapper.TenantMemberMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest(properties = {
		"spring.autoconfigure.exclude=org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration",
		"spring.flyway.enabled=false"
})
class CloudopsHubApplicationTests {
	@MockitoBean
	private AuditLogMapper auditLogMapper;

	@MockitoBean
	private CloudAccountMapper cloudAccountMapper;

	@MockitoBean
	private CloudAccountCredentialMapper cloudAccountCredentialMapper;

	@MockitoBean
	private CloudResourceMapper cloudResourceMapper;

	@MockitoBean
	private SyncJobMapper syncJobMapper;

	@MockitoBean
	private PlatformTransactionManager transactionManager;

	@MockitoBean
	private PlatformUserMapper platformUserMapper;

	@MockitoBean
	private PlatformUserCredentialMapper platformUserCredentialMapper;

	@MockitoBean
	private TenantMemberMapper tenantMemberMapper;
	@MockitoBean
	private TenantMapper tenantMapper;

	@Test
	void contextLoads() {
	}

}
