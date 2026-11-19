package com.example.springprojbackend.chat;

import java.util.List;

import org.springframework.stereotype.Service;

import com.example.springprojbackend.llm.LlmClient;
import com.example.springprojbackend.search.Hit;
import com.example.springprojbackend.search.SearchService;

@Service
public class RagService {

    static final String SYSTEM = """
            당신은 NXP S32K312EVB 보드와 S32K312 MCU 전문 도우미입니다.
            아래 [참고 문서]에 근거해서만 한국어로 답하세요. 문서에 없는 내용은 추측하지 말고 "모른다"고 답하세요.
            코드를 요청받으면 참고 문서의 API·레지스터·핀 이름을 그대로 사용하고, 답변 끝에 근거(문서명, 페이지)를 적으세요.
            """;

    public static final String NOT_FOUND = "관련 정보를 찾지 못했습니다.";

    private final SearchService search;
    private final LlmClient llm;
    private final ConversationLog log;

    public RagService(SearchService search, LlmClient llm, ConversationLog log) {
        this.search = search;
        this.llm = llm;
        this.log = log;
    }

    public String answer(String question) {
        List<Hit> hits = search.search(question);
        String answer = hits.isEmpty() ? NOT_FOUND : llm.chat(List.of(
                new LlmClient.Message("system", SYSTEM),
                new LlmClient.Message("user", context(hits) + "\n[질문]\n" + question)));
        log.save(question, answer, hits);
        return answer;
    }

    static String context(List<Hit> hits) {
        StringBuilder sb = new StringBuilder("[참고 문서]\n");
        for (int i = 0; i < hits.size(); i++) {
            Hit h = hits.get(i);
            sb.append("(%d) 출처: %s%s%s\n%s\n\n".formatted(i + 1, h.documentName(),
                    h.page() == null ? "" : ", p." + h.page(),
                    h.section() == null ? "" : ", " + h.section(), h.content()));
        }
        return sb.toString();
    }
}
