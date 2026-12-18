package com.debate.backend.dto;

import java.util.LinkedHashMap;
import java.util.Map;

public class ConsensusDto {
    private String query;
    private String reasoning;
    private String finalAnswer;
    private double confidenceScore;
    private String judgeModel;
    private String majorityTopAnswer;
    private double majorityTotalWeight;
    private double majorityAvgConfidence;
    private boolean unanimous;
    private Map<String, Double> voteTally = new LinkedHashMap<>();

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public String getReasoning() {
        return reasoning;
    }

    public void setReasoning(String reasoning) {
        this.reasoning = reasoning;
    }

    public String getFinalAnswer() {
        return finalAnswer;
    }

    public void setFinalAnswer(String finalAnswer) {
        this.finalAnswer = finalAnswer;
    }

    public double getConfidenceScore() {
        return confidenceScore;
    }

    public void setConfidenceScore(double confidenceScore) {
        this.confidenceScore = confidenceScore;
    }

    public String getJudgeModel() {
        return judgeModel;
    }

    public void setJudgeModel(String judgeModel) {
        this.judgeModel = judgeModel;
    }

    public String getMajorityTopAnswer() {
        return majorityTopAnswer;
    }

    public void setMajorityTopAnswer(String majorityTopAnswer) {
        this.majorityTopAnswer = majorityTopAnswer;
    }

    public double getMajorityTotalWeight() {
        return majorityTotalWeight;
    }

    public void setMajorityTotalWeight(double majorityTotalWeight) {
        this.majorityTotalWeight = majorityTotalWeight;
    }

    public double getMajorityAvgConfidence() {
        return majorityAvgConfidence;
    }

    public void setMajorityAvgConfidence(double majorityAvgConfidence) {
        this.majorityAvgConfidence = majorityAvgConfidence;
    }

    public boolean isUnanimous() {
        return unanimous;
    }

    public void setUnanimous(boolean unanimous) {
        this.unanimous = unanimous;
    }

    public Map<String, Double> getVoteTally() {
        return voteTally;
    }

    public void setVoteTally(Map<String, Double> voteTally) {
        this.voteTally = voteTally;
    }
}
