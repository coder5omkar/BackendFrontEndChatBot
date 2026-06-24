package com.chatbot.model;

import java.util.List;

public class ModelInfo {
    private String provider;
    private List<String> models;

    public ModelInfo() {}
    public ModelInfo(String provider, List<String> models) {
        this.provider = provider;
        this.models = models;
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public List<String> getModels() { return models; }
    public void setModels(List<String> models) { this.models = models; }
}
