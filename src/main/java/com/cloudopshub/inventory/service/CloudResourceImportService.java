package com.cloudopshub.inventory.service;

import java.util.List;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CloudResourceImportService {
	private final TenantMemberService tenantMemberService;
	private final CloudAccountService cloudAccountService;
	private final CloudInstanceReader reader;
	private final CloudResourceBatchWriter writer;

	CloudResourceImportService(TenantMemberService tenantMemberService, CloudAccountService cloudAccountService,
			CloudInstanceReader reader, CloudResourceBatchWriter writer) {
		this.tenantMemberService = tenantMemberService;
		this.cloudAccountService = cloudAccountService;
		this.reader = reader;
		this.writer = writer;
	}

	/** Imports observations for a trusted operator and returns the number of snapshots read. */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public int importVmInstances(long tenantId, long cloudAccountId, long operatorUserId) {
		tenantMemberService.requireTenantAdmin(tenantId, operatorUserId);
		var account = cloudAccountService.findAccountReference(tenantId, cloudAccountId)
				.orElseThrow(CloudAccountNotFoundException::new);
		List<VmInstanceSnapshot> snapshots = reader.readVmInstances(account);
		if (!snapshots.isEmpty()) {
			writer.write(tenantId, cloudAccountId, snapshots);
		}
		return snapshots.size();
	}
}
