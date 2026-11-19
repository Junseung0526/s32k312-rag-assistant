package com.example.springprojbackend.ingestion;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.example.springprojbackend.embedding.EmbeddingClient;

// 로컬/CI의 pgvector DB가 필요하다 (docker compose up -d db). 임베딩은 가짜로 대체.
@SpringBootTest
class IndexingServiceTest {

    static boolean fail;

    @TestConfiguration
    static class Fake {
        @Bean @Primary
        EmbeddingClient fakeEmbedding() {
            return (texts, type) -> {
                if (fail) throw new IllegalStateException("embedding down");
                return texts.stream().map(t -> new float[1024]).toList();
            };
        }
    }

    @Autowired IndexingService service;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void clean() {
        fail = false;
        jdbc.sql("DELETE FROM document").update();
    }

    private int chunkCount() {
        return jdbc.sql("SELECT count(*) FROM document_chunk").query(Integer.class).single();
    }

    @Test
    void indexesThenSkipsSameFileThenReindexesChangedFile() throws Exception {
        var first = service.index("a.md", "# T\nhello hello hello hello hello".getBytes());
        assertFalse(first.skipped());
        assertEquals(1, chunkCount());

        assertTrue(service.index("a.md", "# T\nhello hello hello hello hello".getBytes()).skipped());

        var changed = service.index("a.md", "# T\nhello world hello world hello\n# U\nbye bye bye bye bye bye bye bye".getBytes());
        assertFalse(changed.skipped());
        assertEquals(first.documentId(), changed.documentId());
        assertEquals(2, chunkCount());
    }

    @Test
    void embeddingFailureKeepsOldChunks() throws Exception {
        service.index("a.md", "# T\nhello hello hello hello hello".getBytes());
        fail = true;
        assertThrows(IllegalStateException.class, () -> service.index("a.md", "# T\nchanged changed changed changed".getBytes()));
        assertEquals(1, chunkCount());
        assertEquals("hello hello hello hello hello", jdbc.sql("SELECT content FROM document_chunk").query(String.class).single());
    }
}
