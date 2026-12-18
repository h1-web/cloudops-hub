package com.cloudopshub.cloudaccount.adapter;

import java.util.List;

import com.cloudopshub.cloudaccount.adapter.CloudInstanceReadException.Reason;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.AccountReference;
import com.cloudopshub.cloudaccount.adapter.CloudInstanceReader.VmInstanceSnapshot;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Dispatches a provider read to the adapter matching {@link AccountReference#provider()}.
 * The rest of the application keeps depending on the single {@link CloudInstanceReader} bean.
 */
@Primary
@Component
public class CloudInstanceReaderRouter implements CloudInstanceReader {
	private static final String MOCK = "MOCK";
	private final CloudInstanceReader mock;
	private final CloudInstanceReader http;

	public CloudInstanceReaderRouter(MockCloudInstanceReader mock, HttpCloudInstanceReader http) {
		this.mock = mock;
		this.http = http;
	}

	@Override
	public List<VmInstanceSnapshot> readVmInstances(AccountReference account) {
		return switch (account.provider() == null ? "" : account.provider()) {
			case MOCK -> mock.readVmInstances(account);
			case HttpCloudInstanceReader.PROVIDER -> http.readVmInstances(account);
			default -> throw new CloudInstanceReadException(Reason.UNSUPPORTED_PROVIDER, "Cloud provider is not supported");
		};
	}
}
