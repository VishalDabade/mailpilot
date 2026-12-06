package com.mailpilot.common.tenant;

/** Tenant-owned data was accessed without a tenant in the context. Always a programming error. */
public class TenantNotBoundException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public TenantNotBoundException() {
        super("No tenant is bound to the current request; tenant-owned data cannot be accessed.");
    }
}
