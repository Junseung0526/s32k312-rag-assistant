package com.example.springprojbackend.web;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1")
public class ExtraController {

    private final JdbcClient jdbc;
    private final DocumentController auth; // JWT 검사 재사용

    public ExtraController(JdbcClient jdbc, DocumentController auth) {
        this.jdbc = jdbc;
        this.auth = auth;
    }

    // 문서 목록
    @GetMapping("/documents")
    public Map<String, Object> documents() {
        List<Map<String, Object>> docs = jdbc.sql("""
                SELECT d.id::text AS id, d.name AS filename, d.size, d.created_at::text AS "createdAt",
                       (SELECT count(*) FROM document_chunk c WHERE c.document_id = d.id) AS chunks
                FROM document d ORDER BY d.id""").query().listOfRows();
        return Map.of("status", "success", "documents", docs);
    }

    // 문서 삭제 (JWT 필요, 청크는 ON DELETE CASCADE)
    @DeleteMapping("/document/{id}")
    public ResponseEntity<Map<String, Object>> delete(@RequestHeader(value = "Authorization", required = false) String token,
                                                      @PathVariable long id) {
        if (!auth.authorized(token)) return DocumentController.error(HttpStatus.UNAUTHORIZED, "토큰에 오류가 있습니다.");
        int n = jdbc.sql("DELETE FROM document WHERE id = ?").param(id).update();
        if (n == 0) return DocumentController.error(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다.");
        return ResponseEntity.ok(Map.of("status", "success", "id", String.valueOf(id)));
    }

    // 최근 질문·답변 기록
    @GetMapping("/history")
    public Map<String, Object> history(@RequestParam(defaultValue = "10") int limit) {
        List<Map<String, Object>> rows = jdbc.sql("""
                SELECT q.content AS query, a.content AS answer, a.created_at::text AS "createdAt"
                FROM message a JOIN message q ON q.conversation_id = a.conversation_id AND q.role = 'user'
                WHERE a.role = 'assistant' ORDER BY a.id DESC LIMIT ?""").param(limit).query().listOfRows();
        return Map.of("status", "success", "history", rows);
    }
}
