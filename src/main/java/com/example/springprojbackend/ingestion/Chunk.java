package com.example.springprojbackend.ingestion;

/** section은 임베딩 텍스트 앞에 붙는 제목, page는 출처용(없으면 null). */
public record Chunk(String section, Integer page, String content) {
    public String embeddingText() {
        return section == null || section.isBlank() ? content : section + "\n" + content;
    }
}
