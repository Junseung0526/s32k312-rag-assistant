package com.example.springprojbackend.eval;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.example.springprojbackend.chat.RagService;
import com.example.springprojbackend.search.Hit;
import com.example.springprojbackend.search.SearchService;

/**
 * 검색 품질 평가 (제안서 4.3). app.eval-file=docs/eval-set.tsv 로 실행하면 벡터 단독과 하이브리드의
 * Recall@k(k = SearchService.TOP_K), MRR, 무관 질문 차단율을 출력한다.
 * TSV 열: 질문 | 문서명(무관 질문은 NONE) | 정답 페이지(쉼표) | 청크에 포함돼야 할 키워드(선택)
 */
@Component
@ConditionalOnProperty("app.eval-file")
public class EvalRunner implements ApplicationRunner {

    public record Case(String question, String doc, List<Integer> pages, String keyword) {
        boolean irrelevant() { return "NONE".equals(doc); }

        boolean correct(Hit h) {
            return h.documentName().equals(doc)
                    && (pages.contains(h.page()) || (!keyword.isEmpty() && h.content().contains(keyword)));
        }
    }

    public record Score(double recall, double mrr, double blocked) {}

    private final SearchService search;
    private final RagService rag;
    private final Path file;

    public EvalRunner(SearchService search, RagService rag, @Value("${app.eval-file}") Path file) {
        this.search = search;
        this.rag = rag;
        this.file = file;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        List<Case> cases = load(Files.readAllLines(file));
        System.out.println("=== 검색 품질 평가 (" + cases.size() + "문항) ===");
        report("벡터 단독", score(cases, search::searchVectorOnly));
        report("하이브리드", score(cases, search::search));
        report("하이브리드+영문 재작성", score(cases, rag::retrieve));
    }

    private static void report(String name, Score s) {
        System.out.printf("%-8s Recall@%d=%.2f  MRR=%.2f  무관 질문 차단율=%.2f%n", name, SearchService.TOP_K, s.recall(), s.mrr(), s.blocked());
    }

    public static Score score(List<Case> cases, Function<String, List<Hit>> searcher) {
        int rel = 0, found = 0, irr = 0, blocked = 0;
        double rr = 0;
        for (Case c : cases) {
            List<Hit> hits = searcher.apply(c.question());
            if (c.irrelevant()) {
                irr++;
                if (hits.isEmpty()) blocked++;
                continue;
            }
            rel++;
            boolean ok = false;
            for (int i = 0; i < hits.size() && !ok; i++) {
                if (c.correct(hits.get(i))) { found++; rr += 1.0 / (i + 1); ok = true; }
            }
            if (!ok) System.out.println("  미검출: " + c.question());
        }
        return new Score(rel == 0 ? 0 : (double) found / rel, rel == 0 ? 0 : rr / rel, irr == 0 ? 0 : (double) blocked / irr);
    }

    static List<Case> load(List<String> lines) {
        List<Case> out = new ArrayList<>();
        for (String l : lines) {
            if (l.isBlank() || l.startsWith("#")) continue;
            String[] c = l.split("\t", -1);
            List<Integer> pages = c.length > 2 && !c[2].isBlank()
                    ? java.util.Arrays.stream(c[2].split(",")).map(String::strip).map(Integer::valueOf).toList() : List.of();
            out.add(new Case(c[0].strip(), c[1].strip(), pages, c.length > 3 ? c[3].strip() : ""));
        }
        return out;
    }
}
