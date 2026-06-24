package com.chatbot.model;

public class ChatResponse {
    private String content;
    private String model;
    private String provider;

    public ChatResponse() {}
    public ChatResponse(String content, String model, String provider) {
        this.content = content;
        this.model = model;
        this.provider = provider;
    }

    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
}
