package com.cloudopshub.cloudaccount.adapter;

import java.time.Instant;
import java.util.List;

public interface CloudInstanceReader {
	/**
	 * Reads VM snapshots for an account that the caller has already resolved within its tenant.
	 *
	 * @return the snapshots, or an empty list if the read succeeds without finding any instances
	 * @throws CloudInstanceReadException if the provider cannot complete the read
	 */
	List<VmInstanceSnapshot> readVmInstances(AccountReference account);

	record AccountReference(String provider, String externalAccountId) {
	}

	record VmInstanceSnapshot(String externalResourceId, String displayName, String region, Status status,
			Instant observedAt) {
		public String resourceType() {
			return "VM_INSTANCE";
		}
	}

	enum Status {
		RUNNING, STOPPED, UNKNOWN
	}
}
