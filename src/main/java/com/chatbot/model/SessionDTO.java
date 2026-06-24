package com.chatbot.model;

import java.time.LocalDateTime;

public class SessionDTO {
    private Long id;
    private String name;
    private String provider;
    private String model;
    private LocalDateTime createdAt;
    private int messageCount;

    public SessionDTO() {}

    public SessionDTO(ChatSession s, int messageCount) {
        this.id = s.getId();
        this.name = s.getName();
        this.provider = s.getProvider();
        this.model = s.getModel();
        this.createdAt = s.getCreatedAt();
        this.messageCount = messageCount;
    }

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getModel() { return model; }
    public void setModel(String model) { this.model = model; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public int getMessageCount() { return messageCount; }
    public void setMessageCount(int messageCount) { this.messageCount = messageCount; }
}
