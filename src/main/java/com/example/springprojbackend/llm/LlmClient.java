package com.example.springprojbackend.llm;

import java.util.List;

public interface LlmClient {
    record Message(String role, String content) {}

    String chat(List<Message> messages);
}
