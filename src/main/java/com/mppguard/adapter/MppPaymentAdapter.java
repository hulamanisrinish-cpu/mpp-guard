package com.mppguard.adapter;

import com.mppguard.port.PaymentProviderAdapter;
import com.mppguard.port.ProviderCapabilities;
import com.mppguard.port.ProviderRequest;
import com.mppguard.port.ProviderResult;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Deliberate, documented stub for the Machine Payments Protocol.
 *
 * <p>MPP is an open protocol in which a client receives an HTTP {@code 402}
 * challenge, retries with a payment {@code Credential}, and receives the
 * resource together with a {@code Receipt}. Implementing that faithfully
 * requires the IETF draft and a reference implementation to test against; until
 * then this class exists only to document the intended seam.
 *
 * <p><strong>MPP compatibility is unverified and unimplemented.</strong> The
 * adapter is disabled by default and refuses to start when enabled, because a
 * half-implemented payment adapter that silently returns a value would be worse
 * than no adapter at all.
 */
@Component
@ConditionalOnProperty(prefix = "mppguard.mpp", name = "enabled", havingValue = "true")
public class MppPaymentAdapter implements PaymentProviderAdapter {

    public static final String PROTOCOL = "mpp";

    public MppPaymentAdapter() {
        throw new IllegalStateException(
                "The MPP adapter is not implemented. MPP protocol compatibility has not been verified; "
                        + "leave mppguard.mpp.enabled=false. See docs/adr/.");
    }

    @Override
    public String protocolId() {
        return PROTOCOL;
    }

    @Override
    public ProviderCapabilities capabilities() {
        throw new UnsupportedOperationException("MPP adapter is not implemented");
    }

    @Override
    public ProviderResult authorize(ProviderRequest request) {
        throw new UnsupportedOperationException("MPP adapter is not implemented");
    }
}
