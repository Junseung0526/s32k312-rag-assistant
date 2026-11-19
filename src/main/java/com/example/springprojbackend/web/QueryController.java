package com.example.springprojbackend.web;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.springprojbackend.chat.RagService;

@RestController
@RequestMapping("/api/v1")
public class QueryController {

    private static final Logger log = LoggerFactory.getLogger(QueryController.class);

    record QueryRequest(String query) {}

    private final RagService rag;

    public QueryController(RagService rag) {
        this.rag = rag;
    }

    // 명세가 GET + JSON body 이다.
    @GetMapping("/query")
    public Map<String, String> query(@RequestBody(required = false) QueryRequest req) {
        if (req == null || req.query() == null || req.query().isBlank()) {
            return Map.of("status", "fail", "content", "질문을 입력해주세요.");
        }
        try {
            return Map.of("status", "success", "content", rag.answer(req.query().strip()));
        } catch (Exception e) {
            log.warn("질의 처리 실패: {}", e.toString());
            return Map.of("status", "fail", "content", "내부에서 처리하지 못했습니다.");
        }
    }
}
