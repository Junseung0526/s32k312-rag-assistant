package com.example.springprojbackend.embedding;

import java.util.List;

public interface EmbeddingClient {
    /** type: "query" 또는 "document" (Qwen 서버의 구분값). */
    List<float[]> embed(List<String> texts, String type);
}
