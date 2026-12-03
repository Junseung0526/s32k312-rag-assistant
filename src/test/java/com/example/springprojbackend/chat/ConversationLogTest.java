package com.example.springprojbackend.chat;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.example.springprojbackend.ingestion.IndexingService;
import com.example.springprojbackend.search.Hit;

// 로컬/CI의 pgvector DB 필요.
@SpringBootTest
class ConversationLogTest {

    @Autowired ConversationLog log;
    @Autowired JdbcClient jdbc;

    @Test
    void savesQuestionAnswerAndCopiesSourceThatSurvivesReindex() {
        jdbc.sql("DELETE FROM document").update();
        long doc = jdbc.sql("INSERT INTO document(name, content_hash, index_version) VALUES ('hw.pdf','h',1) RETURNING id")
                .query(Long.class).single();
        long chunk = jdbc.sql("INSERT INTO document_chunk(document_id, content, section, page, embedding, content_tsv) "
                        + "VALUES (?, 'RED LED는 PTA29', '6 LED', 18, ?::vector, to_tsvector('simple','x')) RETURNING id")
                .params(doc, IndexingService.toVector(new float[1024])).query(Long.class).single();
        String question = "질".repeat(60); // 제목은 50자로 자른다

        log.save(question, "PTA29입니다.", List.of(new Hit(chunk, "hw.pdf", "6 LED", 18, "RED LED는 PTA29", 0.8)));

        long msg = jdbc.sql("SELECT max(id) FROM message WHERE role = 'assistant'").query(Long.class).single();
        assertEquals("PTA29입니다.", jdbc.sql("SELECT content FROM message WHERE id = ?").param(msg).query(String.class).single());
        assertEquals(50, jdbc.sql("SELECT length(c.title) FROM conversation c JOIN message m ON m.conversation_id = c.id WHERE m.id = ?")
                .param(msg).query(Integer.class).single());

        jdbc.sql("DELETE FROM document").update(); // 재색인으로 청크가 사라져도
        var src = jdbc.sql("SELECT chunk_id, document_name, page FROM message_source WHERE message_id = ?").param(msg)
                .query((rs, i) -> new Object[]{rs.getObject(1), rs.getString(2), rs.getInt(3)}).single();
        assertNull(src[0]);
        assertEquals("hw.pdf", src[1]); // 출처 정보는 남는다
        assertEquals(18, src[2]);
    }
}
