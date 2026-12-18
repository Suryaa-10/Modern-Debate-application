package com.debate.backend.dto;

import java.util.ArrayList;
import java.util.List;

public class DebateResultDto {
    private String query;
    private int roundsCompleted;
    private int maxRounds;
    private boolean earlyExit;
    private String earlyExitReason;
    private double earlyExitConfidenceThreshold;
    private List<DebateRoundDto> rounds = new ArrayList<>();
    private ConsensusDto finalConsensus;
    private long durationMs;

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public int getRoundsCompleted() {
        return roundsCompleted;
    }

    public void setRoundsCompleted(int roundsCompleted) {
        this.roundsCompleted = roundsCompleted;
    }

    public int getMaxRounds() {
        return maxRounds;
    }

    public void setMaxRounds(int maxRounds) {
        this.maxRounds = maxRounds;
    }

    public boolean isEarlyExit() {
        return earlyExit;
    }

    public void setEarlyExit(boolean earlyExit) {
        this.earlyExit = earlyExit;
    }

    public String getEarlyExitReason() {
        return earlyExitReason;
    }

    public void setEarlyExitReason(String earlyExitReason) {
        this.earlyExitReason = earlyExitReason;
    }

    public double getEarlyExitConfidenceThreshold() {
        return earlyExitConfidenceThreshold;
    }

    public void setEarlyExitConfidenceThreshold(double earlyExitConfidenceThreshold) {
        this.earlyExitConfidenceThreshold = earlyExitConfidenceThreshold;
    }

    public List<DebateRoundDto> getRounds() {
        return rounds;
    }

    public void setRounds(List<DebateRoundDto> rounds) {
        this.rounds = rounds;
    }

    public ConsensusDto getFinalConsensus() {
        return finalConsensus;
    }

    public void setFinalConsensus(ConsensusDto finalConsensus) {
        this.finalConsensus = finalConsensus;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }
}
