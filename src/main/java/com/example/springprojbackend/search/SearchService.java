package com.example.springprojbackend.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.example.springprojbackend.embedding.EmbeddingClient;
import com.example.springprojbackend.ingestion.IndexingService;

/** 벡터(코사인) + 키워드(ts_rank) 각 상위 20개를 RRF로 합쳐 top-5 (제안서 4.2). */
@Service
public class SearchService {

    static final int CANDIDATES = 20;
    static final int TOP_K = 5;
    static final int RRF_K = 60;
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+");
    private static final Pattern ASCII_WORD = Pattern.compile("[a-z0-9_]+");

    private static final String SELECT = "SELECT c.id, d.name, c.section, c.page, c.content";
    private static final String JOIN = " FROM document_chunk c JOIN document d ON d.id = c.document_id ";

    private final EmbeddingClient embeddings;
    private final JdbcClient jdbc;
    private final double minSimilarity;

    public SearchService(EmbeddingClient embeddings, JdbcClient jdbc,
                         @Value("${app.rag.min-similarity}") double minSimilarity) {
        this.embeddings = embeddings;
        this.jdbc = jdbc;
        this.minSimilarity = minSimilarity;
    }

    /** 근거가 되는 결과가 없으면 빈 목록 (호출자는 LLM을 부르지 않는다). */
    public List<Hit> search(String query) {
        List<Hit> vector = vector(query);
        List<Hit> keyword = keyword(query);
        // "오늘", "메뉴" 같은 일반 단어 일치는 근거로 보지 않는다. 핀·부품 이름 같은 식별자가 걸린 경우만 인정.
        List<String> ids = identifiers(query);
        boolean grounded = keyword.stream().anyMatch(h -> ids.stream().anyMatch(h.content().toLowerCase()::contains))
                || vector.stream().anyMatch(h -> h.similarity() >= minSimilarity);
        return grounded ? rrf(vector, keyword) : List.of();
    }

    /** "PTA0는" → "pta0". 영문+숫자가 섞이거나 '_'가 있는 단어(핀·부품·함수 이름). */
    static List<String> identifiers(String q) {
        List<String> out = new ArrayList<>();
        Matcher m = ASCII_WORD.matcher(q.toLowerCase());
        while (m.find()) {
            String w = m.group();
            if (w.contains("_") || (w.matches(".*\\d.*") && w.matches(".*[a-z].*"))) out.add(w);
        }
        return out;
    }

    /** 평가용: 키워드 검색 없이 벡터 검색만 사용한다 (하이브리드와 비교). */
    public List<Hit> searchVectorOnly(String query) {
        List<Hit> vector = vector(query);
        boolean grounded = vector.stream().anyMatch(h -> h.similarity() >= minSimilarity);
        return grounded ? vector.subList(0, Math.min(TOP_K, vector.size())) : List.of();
    }

    private List<Hit> vector(String query) {
        String vec = IndexingService.toVector(embeddings.embed(List.of(query), "query").getFirst());
        return jdbc.sql(SELECT + ", 1 - (c.embedding <=> ?::vector) AS sim" + JOIN
                        + "ORDER BY c.embedding <=> ?::vector LIMIT " + CANDIDATES)
                .params(vec, vec)
                .query((rs, i) -> new Hit(rs.getLong(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), rs.getDouble(6)))
                .list();
    }

    private List<Hit> keyword(String query) {
        String tsq = toTsQuery(query);
        return tsq.isEmpty() ? List.of() : jdbc.sql(SELECT + JOIN
                        + "WHERE c.content_tsv @@ to_tsquery('simple', ?) "
                        + "ORDER BY ts_rank(c.content_tsv, to_tsquery('simple', ?)) DESC LIMIT " + CANDIDATES)
                .params(tsq, tsq)
                .query((rs, i) -> new Hit(rs.getLong(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), null))
                .list();
    }

    static List<Hit> rrf(List<Hit> vector, List<Hit> keyword) {
        Map<Long, Double> score = new LinkedHashMap<>();
        Map<Long, Hit> byId = new LinkedHashMap<>();
        for (var list : List.of(vector, keyword)) {
            for (int rank = 0; rank < list.size(); rank++) {
                Hit h = list.get(rank);
                score.merge(h.chunkId(), 1.0 / (RRF_K + rank + 1), Double::sum);
                byId.merge(h.chunkId(), h, (a, b) -> a.similarity() != null ? a : b);
            }
        }
        List<Hit> out = new ArrayList<>(byId.values());
        out.sort(Comparator.comparingDouble((Hit h) -> score.get(h.chunkId())).reversed());
        return out.subList(0, Math.min(TOP_K, out.size()));
    }

    /** "PTA0는 뭐야" → "pta0는 | 뭐야 | pta0" (plainto_tsquery는 AND라 자연어 질문엔 너무 엄격하다). 조사가 붙은 식별자도 찾도록 추가. */
    static String toTsQuery(String q) {
        var words = new java.util.LinkedHashSet<String>();
        Matcher m = WORD.matcher(q);
        while (m.find()) words.add(m.group().toLowerCase());
        words.addAll(identifiers(q));
        return String.join(" | ", words);
    }
}
