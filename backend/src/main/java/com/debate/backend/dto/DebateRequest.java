package com.debate.backend.dto;

import java.util.ArrayList;
import java.util.List;

public class DebateRequest {
    private String requestId;
    private String query;
    private List<ChatTurnDto> conversationHistory = new ArrayList<>();
    private DebateSettingsDto settings = new DebateSettingsDto();

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public List<ChatTurnDto> getConversationHistory() {
        return conversationHistory;
    }

    public void setConversationHistory(List<ChatTurnDto> conversationHistory) {
        this.conversationHistory = conversationHistory != null ? conversationHistory : new ArrayList<>();
    }

    public DebateSettingsDto getSettings() {
        return settings;
    }

    public void setSettings(DebateSettingsDto settings) {
        this.settings = settings != null ? settings : new DebateSettingsDto();
    }

    public static class ChatTurnDto {
        private String question;
        private String answer;

        public String getQuestion() {
            return question;
        }

        public void setQuestion(String question) {
            this.question = question;
        }

        public String getAnswer() {
            return answer;
        }

        public void setAnswer(String answer) {
            this.answer = answer;
        }
    }
}
