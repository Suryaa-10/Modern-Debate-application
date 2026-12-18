package com.debate.backend.dto;

public class TestConnectionResponse {
    private boolean success;
    private String message;
    private String model;
    private long latencyMs;

    public TestConnectionResponse(boolean success, String message, String model, long latencyMs) {
        this.success = success;
        this.message = message;
        this.model = model;
        this.latencyMs = latencyMs;
    }

    public boolean isSuccess() {
        return success;
    }

    public String getMessage() {
        return message;
    }

    public String getModel() {
        return model;
    }

    public long getLatencyMs() {
        return latencyMs;
    }
}
