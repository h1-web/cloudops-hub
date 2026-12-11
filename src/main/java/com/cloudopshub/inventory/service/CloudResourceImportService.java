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
		List<VmInstanceSnapshot> snapshots = readVmInstances(tenantId, cloudAccountId, operatorUserId);
		if (!snapshots.isEmpty()) {
			writer.write(tenantId, cloudAccountId, snapshots);
		}
		return snapshots.size();
	}

	/** Resolves the recorded operator and account before reading from the provider. */
	@Transactional(propagation = Propagation.NOT_SUPPORTED)
	public List<VmInstanceSnapshot> readVmInstances(long tenantId, long cloudAccountId, long operatorUserId) {
		tenantMemberService.requireTenantAdmin(tenantId, operatorUserId);
		var account = cloudAccountService.findAccountReference(tenantId, cloudAccountId)
				.orElseThrow(CloudAccountNotFoundException::new);
		return reader.readVmInstances(account);
	}

	/** Writes observations previously read for this tenant and account as part of the caller's transaction. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void writeVmInstancesInTransaction(long tenantId, long cloudAccountId, List<VmInstanceSnapshot> snapshots) {
		writer.writeObservations(tenantId, cloudAccountId, snapshots);
	}
}
