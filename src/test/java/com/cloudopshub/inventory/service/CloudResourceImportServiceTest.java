package com.cloudopshub.inventory.service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.Status;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import com.cloudopshub.cloudaccount.service.CloudAccountNotFoundException;
import com.cloudopshub.cloudaccount.service.CloudAccountService;
import com.cloudopshub.tenant.service.TenantAdminRequiredException;
import com.cloudopshub.tenant.service.TenantMemberService;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CloudResourceImportServiceTest {
	private static final long TENANT_ID = 101;
	private static final long ACCOUNT_ID = 501;
	private static final long OPERATOR_ID = 7;
	private static final AccountReference ACCOUNT = new AccountReference("MOCK", "mock-acct-a");

	private final TenantMemberService members = mock(TenantMemberService.class);
	private final CloudAccountService accounts = mock(CloudAccountService.class);
	private final CloudInstanceReader reader = mock(CloudInstanceReader.class);
	private final CloudResourceBatchWriter writer = mock(CloudResourceBatchWriter.class);
	private final CloudResourceImportService service = new CloudResourceImportService(members, accounts, reader, writer);

	@Test
	void authorizesBeforeLookingUpTheAccountAndWritingObservations() {
		List<VmInstanceSnapshot> snapshots = List.of(new VmInstanceSnapshot("vm-Case-A", "网关", "mock-cn-north",
				Status.RUNNING, Instant.parse("2026-12-10T02:00:00Z")));
		when(accounts.findAccountReference(TENANT_ID, ACCOUNT_ID)).thenReturn(Optional.of(ACCOUNT));
		when(reader.readVmInstances(ACCOUNT)).thenReturn(snapshots);

		assertThat(service.importVmInstances(TENANT_ID, ACCOUNT_ID, OPERATOR_ID)).isEqualTo(1);

		var order = inOrder(members, accounts, reader, writer);
		order.verify(members).requireTenantAdmin(TENANT_ID, OPERATOR_ID);
		order.verify(accounts).findAccountReference(TENANT_ID, ACCOUNT_ID);
		order.verify(reader).readVmInstances(ACCOUNT);
		order.verify(writer).write(TENANT_ID, ACCOUNT_ID, snapshots);
	}

	@Test
	void unauthorizedOperatorCannotLookUpTheAccountOrWrite() {
		doThrow(new TenantAdminRequiredException()).when(members).requireTenantAdmin(TENANT_ID, OPERATOR_ID);

		assertThatThrownBy(() -> service.importVmInstances(TENANT_ID, ACCOUNT_ID, OPERATOR_ID))
				.isInstanceOf(TenantAdminRequiredException.class);
		verifyNoInteractions(accounts, reader, writer);
	}

	@Test
	void accountMissingFromTheTenantCannotBeRead() {
		when(accounts.findAccountReference(TENANT_ID, ACCOUNT_ID)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.importVmInstances(TENANT_ID, ACCOUNT_ID, OPERATOR_ID))
				.isInstanceOf(CloudAccountNotFoundException.class);
		verifyNoInteractions(reader, writer);
	}

	@Test
	void readFailurePropagatesWithoutWriting() {
		var failure = new CloudInstanceReadException(Reason.MOCK_FAILURE, "simulated read failure");
		when(accounts.findAccountReference(TENANT_ID, ACCOUNT_ID)).thenReturn(Optional.of(ACCOUNT));
		when(reader.readVmInstances(ACCOUNT)).thenThrow(failure);

		assertThatThrownBy(() -> service.importVmInstances(TENANT_ID, ACCOUNT_ID, OPERATOR_ID)).isSameAs(failure);
		verifyNoInteractions(writer);
	}

	@Test
	void emptyReadReturnsZeroWithoutWriting() {
		when(accounts.findAccountReference(TENANT_ID, ACCOUNT_ID)).thenReturn(Optional.of(ACCOUNT));
		when(reader.readVmInstances(ACCOUNT)).thenReturn(List.of());

		assertThat(service.importVmInstances(TENANT_ID, ACCOUNT_ID, OPERATOR_ID)).isZero();
		verifyNoInteractions(writer);
	}
}
