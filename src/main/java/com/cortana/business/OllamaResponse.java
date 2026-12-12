package com.cortana.business;

public record OllamaResponse(String text, int tokensGenerated, boolean isDone) {
    
}