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
            문서에 여러 값이나 선택지(예: 지원 해상도, 설정 옵션)가 있으면 하나만 고르지 말고 모두 나열하세요.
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

    // 개념어를 먼저: API 이름부터 나열하면 "해상도" 같은 질문이 설정 파라미터 청크로 끌려간다.
    static final String REWRITE = """
            Translate the user's question about the NXP S32K312 MCU / S32K312EVB board into one line of English search keywords \
            for English datasheets, reference manuals and AUTOSAR MCAL (RTD) C examples. Start with the technical concepts \
            asked about, translated literally (e.g. 해상도 -> resolution bits). Add the peripheral and pin names. Add likely \
            MCAL API names (e.g. Dio_FlipChannel, Gpt_EnableNotification) only when the question asks for code or configuration. \
            Output only the keywords.""";

    public String answer(String question) {
        List<Hit> hits = retrieve(question);
        String answer = hits.isEmpty() ? NOT_FOUND : llm.chat(List.of(
                new LlmClient.Message("system", SYSTEM),
                new LlmClient.Message("user", context(hits) + "\n[질문]\n" + question)));
        log.save(question, answer, hits);
        return answer;
    }

    /** 한국어 질문은 영문 검색어를 함께 써서 검색한다. 재작성이 실패해도 원래 질문만으로 검색한다. */
    public List<Hit> retrieve(String question) {
        String alt = null;
        if (question.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.HANGUL)) {
            try {
                alt = llm.chat(List.of(new LlmClient.Message("system", REWRITE), new LlmClient.Message("user", question))).strip();
            } catch (RuntimeException e) {
                alt = null; // LLM 장애 시 검색만은 계속한다
            }
        }
        return search.search(question, alt);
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
