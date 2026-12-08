package com.mppguard.port;

import com.mppguard.domain.exception.UnsupportedProtocolException;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Resolves the adapter for a protocol.
 *
 * <p>Startup fails if two adapters claim the same protocol id, because silently
 * choosing one of them would make payment routing non-deterministic.
 */
@Component
public class ProviderAdapterRegistry {

    private final Map<String, PaymentProviderAdapter> adapters;

    public ProviderAdapterRegistry(List<PaymentProviderAdapter> adapters) {
        this.adapters = adapters.stream()
                .collect(Collectors.toUnmodifiableMap(PaymentProviderAdapter::protocolId, Function.identity()));
    }

    public PaymentProviderAdapter require(String protocol) {
        PaymentProviderAdapter adapter = adapters.get(protocol);
        if (adapter == null) {
            throw new UnsupportedProtocolException(protocol, adapters.keySet());
        }
        return adapter;
    }

    public boolean supports(String protocol) {
        return adapters.containsKey(protocol);
    }

    public Set<String> supportedProtocols() {
        return adapters.keySet();
    }
}
