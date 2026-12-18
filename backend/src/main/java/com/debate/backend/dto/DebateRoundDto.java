package com.debate.backend.dto;

import java.util.LinkedHashMap;
import java.util.Map;

public class DebateRoundDto {
    private int roundNumber;
    private String roundType;
    private Map<String, AgentResponseDto> agents = new LinkedHashMap<>();
    private boolean earlyExitTriggered;
    private String earlyExitReason;

    public int getRoundNumber() {
        return roundNumber;
    }

    public void setRoundNumber(int roundNumber) {
        this.roundNumber = roundNumber;
    }

    public String getRoundType() {
        return roundType;
    }

    public void setRoundType(String roundType) {
        this.roundType = roundType;
    }

    public Map<String, AgentResponseDto> getAgents() {
        return agents;
    }

    public void setAgents(Map<String, AgentResponseDto> agents) {
        this.agents = agents;
    }

    public boolean isEarlyExitTriggered() {
        return earlyExitTriggered;
    }

    public void setEarlyExitTriggered(boolean earlyExitTriggered) {
        this.earlyExitTriggered = earlyExitTriggered;
    }

    public String getEarlyExitReason() {
        return earlyExitReason;
    }

    public void setEarlyExitReason(String earlyExitReason) {
        this.earlyExitReason = earlyExitReason;
    }
}
