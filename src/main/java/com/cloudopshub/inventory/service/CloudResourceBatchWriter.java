package com.cloudopshub.inventory.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.inventory.mapper.CloudResourceMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class CloudResourceBatchWriter {
	private final CloudResourceMapper mapper;

	CloudResourceBatchWriter(CloudResourceMapper mapper) {
		this.mapper = mapper;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void write(long tenantId, long cloudAccountId, List<VmInstanceSnapshot> snapshots) {
		writeObservations(tenantId, cloudAccountId, snapshots);
	}

	void writeObservations(long tenantId, long cloudAccountId, List<VmInstanceSnapshot> snapshots) {
		for (VmInstanceSnapshot snapshot : snapshots) {
			LocalDateTime observedAt = LocalDateTime.ofInstant(snapshot.observedAt().truncatedTo(ChronoUnit.MICROS),
					ZoneOffset.UTC);
			mapper.upsertObservation(tenantId, cloudAccountId, snapshot.resourceType(), snapshot.region(),
					snapshot.externalResourceId().strip(), snapshot.displayName(), snapshot.status().name(), observedAt);
		}
	}
}
