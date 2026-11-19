package com.example.springprojbackend.chat;

import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.example.springprojbackend.search.Hit;

/** 질문·답변·출처를 저장한다. 출처는 문서명·페이지를 복사해 재색인 후에도 남긴다. */
@Component
public class ConversationLog {

    private final JdbcClient jdbc;

    public ConversationLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public void save(String question, String answer, List<Hit> hits) {
        long conv = jdbc.sql("INSERT INTO conversation(title) VALUES (?) RETURNING id")
                .param(question.substring(0, Math.min(50, question.length()))).query(Long.class).single();
        jdbc.sql("INSERT INTO message(conversation_id, role, content) VALUES (?, 'user', ?)").params(conv, question).update();
        long msg = jdbc.sql("INSERT INTO message(conversation_id, role, content) VALUES (?, 'assistant', ?) RETURNING id")
                .params(conv, answer).query(Long.class).single();
        for (Hit h : hits) {
            jdbc.sql("INSERT INTO message_source(message_id, chunk_id, document_name, section, page, similarity) VALUES (?,?,?,?,?,?)")
                    .params(msg, h.chunkId(), h.documentName(), h.section(), h.page(), h.similarity()).update();
        }
    }
}
