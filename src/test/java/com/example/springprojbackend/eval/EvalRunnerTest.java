package com.example.springprojbackend.eval;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.springprojbackend.search.Hit;

class EvalRunnerTest {

    Hit hit(String doc, int page, String text) { return new Hit(1, doc, null, page, text, 0.9); }

    @Test
    void scoresRecallMrrAndBlockRate() {
        var cases = EvalRunner.load(List.of(
                "# comment",
                "q1\ta.pdf\t3\t",
                "q2\ta.pdf\t5\tPTA0",
                "off topic\tNONE\t\t"));
        var s = EvalRunner.score(cases, q -> switch (q) {
            case "q1" -> List.of(hit("a.pdf", 9, "x"), hit("a.pdf", 3, "y")); // 2위에서 정답 → RR 0.5
            case "q2" -> List.of(hit("a.pdf", 1, "PTA0 is LED"));              // 키워드로 정답 → RR 1
            default -> List.of();                                               // 무관 질문 차단
        });
        assertEquals(1.0, s.recall());
        assertEquals(0.75, s.mrr());
        assertEquals(1.0, s.blocked());
    }

    @Test
    void wrongDocumentIsNotCorrect() {
        var cases = EvalRunner.load(List.of("q\ta.pdf\t3\t"));
        assertEquals(0.0, EvalRunner.score(cases, q -> List.of(hit("b.pdf", 3, "x"))).recall());
    }
}
