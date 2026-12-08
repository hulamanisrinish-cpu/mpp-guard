package com.mppguard.domain.exception;

import java.util.Set;

/** No adapter is registered for the requested protocol. */
public class UnsupportedProtocolException extends RuntimeException {

    private final String protocol;
    private final Set<String> supported;

    public UnsupportedProtocolException(String protocol, Set<String> supported) {
        super("Unsupported protocol '" + protocol + "'. Supported protocols: " + supported);
        this.protocol = protocol;
        this.supported = supported;
    }

    public String getProtocol() {
        return protocol;
    }

    public Set<String> getSupported() {
        return supported;
    }
}
