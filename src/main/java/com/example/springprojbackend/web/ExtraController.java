package com.example.springprojbackend.web;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@CrossOrigin // 시험 채점용: 다른 출처(브라우저)에서도 호출 가능하게
@RestController
@RequestMapping("/api/v1")
public class ExtraController {

    private final JdbcClient jdbc;
    private final DocumentController auth; // JWT 검사 재사용

    public ExtraController(JdbcClient jdbc, DocumentController auth) {
        this.jdbc = jdbc;
        this.auth = auth;
    }

    record About(String version, @com.fasterxml.jackson.annotation.JsonProperty("author name") String authorName,
                 @com.fasterxml.jackson.annotation.JsonProperty("author id") String authorId) {}

    @GetMapping("/about")
    public About about() {
        return new About("0.1.1", "김준승", "22260018");
    }

    // DB까지 살아 있는지 본다 (DB가 죽으면 예외 → 500).
    @GetMapping("/health")
    public Map<String, Object> health() {
        return Map.of("status", "UP", "documents", jdbc.sql("SELECT count(*) FROM document").query(Long.class).single());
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

    // 최근 질문·답변 기록 (사용자 질문이 담겨 있어 JWT 필요). 질문마다 대화를 새로 만들어 대화당 user·assistant가 하나씩이다.
    @GetMapping("/history")
    public ResponseEntity<Map<String, Object>> history(@RequestHeader(value = "Authorization", required = false) String token,
                                                       @RequestParam(defaultValue = "10") int limit) {
        if (!auth.authorized(token)) return DocumentController.error(HttpStatus.UNAUTHORIZED, "토큰에 오류가 있습니다.");
        List<Map<String, Object>> rows = jdbc.sql("""
                SELECT q.content AS query, a.content AS answer, a.created_at::text AS "createdAt"
                FROM message a JOIN message q ON q.conversation_id = a.conversation_id AND q.role = 'user'
                WHERE a.role = 'assistant' ORDER BY a.id DESC LIMIT ?""").param(Math.clamp(limit, 1, 100)).query().listOfRows();
        return ResponseEntity.ok(Map.of("status", "success", "history", rows));
    }
}
