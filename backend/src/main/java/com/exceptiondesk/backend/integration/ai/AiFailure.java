package com.exceptiondesk.backend.integration.ai;

/** Fixed, non-secret-bearing failure codes persisted in the workflow. */
public final class AiFailure extends RuntimeException {
    private final String code;
    public AiFailure(String code) {
        super(code);
        this.code = code;
    }
    public String code() { return code; }
}
