package com.debate.backend.dto;

import java.util.HashMap;
import java.util.Map;

/**
 * User-configurable debate and provider settings sent from the Settings page.
 */
public class DebateSettingsDto {
    private String provider = "groq";
    private String apiKey;
    private String customBaseUrl;

    private String agent1Model = "llama-3.3-70b-versatile";
    private String agent2Model = "llama-3.1-8b-instant";
    private String agent3Model = "llama-3.3-70b-versatile";
    private String judgeModel = "llama-3.3-70b-versatile";

    private Map<String, String> agentApiKeys = new HashMap<>();
    private Map<String, String> agentBaseUrls = new HashMap<>();

    private int maxRounds = 3;
    private boolean earlyExitEnabled = true;
    private double earlyExitConfidenceThreshold = 0.60;
    private int maxTokens = 600;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getCustomBaseUrl() {
        return customBaseUrl;
    }

    public void setCustomBaseUrl(String customBaseUrl) {
        this.customBaseUrl = customBaseUrl;
    }

    public String getAgent1Model() {
        return agent1Model;
    }

    public void setAgent1Model(String agent1Model) {
        this.agent1Model = agent1Model;
    }

    public String getAgent2Model() {
        return agent2Model;
    }

    public void setAgent2Model(String agent2Model) {
        this.agent2Model = agent2Model;
    }

    public String getAgent3Model() {
        return agent3Model;
    }

    public void setAgent3Model(String agent3Model) {
        this.agent3Model = agent3Model;
    }

    public String getJudgeModel() {
        return judgeModel;
    }

    public void setJudgeModel(String judgeModel) {
        this.judgeModel = judgeModel;
    }

    public Map<String, String> getAgentApiKeys() {
        return agentApiKeys;
    }

    public void setAgentApiKeys(Map<String, String> agentApiKeys) {
        this.agentApiKeys = agentApiKeys != null ? agentApiKeys : new HashMap<>();
    }

    public Map<String, String> getAgentBaseUrls() {
        return agentBaseUrls;
    }

    public void setAgentBaseUrls(Map<String, String> agentBaseUrls) {
        this.agentBaseUrls = agentBaseUrls != null ? agentBaseUrls : new HashMap<>();
    }

    public int getMaxRounds() {
        return maxRounds;
    }

    public void setMaxRounds(int maxRounds) {
        this.maxRounds = maxRounds;
    }

    public boolean isEarlyExitEnabled() {
        return earlyExitEnabled;
    }

    public void setEarlyExitEnabled(boolean earlyExitEnabled) {
        this.earlyExitEnabled = earlyExitEnabled;
    }

    public double getEarlyExitConfidenceThreshold() {
        return earlyExitConfidenceThreshold;
    }

    public void setEarlyExitConfidenceThreshold(double earlyExitConfidenceThreshold) {
        this.earlyExitConfidenceThreshold = earlyExitConfidenceThreshold;
    }

    public int getMaxTokens() {
        return maxTokens;
    }

    public void setMaxTokens(int maxTokens) {
        this.maxTokens = maxTokens;
    }
}
