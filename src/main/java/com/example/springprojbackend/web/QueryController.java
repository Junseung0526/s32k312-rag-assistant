package com.example.springprojbackend.web;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.RestController;

import com.example.springprojbackend.chat.RagService;

@CrossOrigin // 시험 채점용: 다른 출처(브라우저)에서도 호출 가능하게
@RestController
@RequestMapping("/api/v1")
public class QueryController {

    private static final Logger log = LoggerFactory.getLogger(QueryController.class);

    record QueryRequest(String query) {}

    private final RagService rag;

    public QueryController(RagService rag) {
        this.rag = rag;
    }

    // 명세는 GET + JSON body 이다. newman 등 일부 클라이언트는 GET body를 보내지 않아 ?query= 도 받는다.
    @GetMapping("/query")
    public Map<String, String> query(@RequestBody(required = false) QueryRequest req,
                                     @RequestParam(value = "query", required = false) String param) {
        String q = req != null && req.query() != null && !req.query().isBlank() ? req.query() : param;
        if (q == null || q.isBlank()) {
            return Map.of("status", "fail", "content", "질문을 입력해주세요.");
        }
        try {
            return Map.of("status", "success", "content", rag.answer(q.strip()));
        } catch (Exception e) {
            log.warn("질의 처리 실패: {}", e.toString());
            return Map.of("status", "fail", "content", "내부에서 처리하지 못했습니다.");
        }
    }
}
