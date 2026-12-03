package com.example.springprojbackend.search;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import com.example.springprojbackend.embedding.EmbeddingClient;
import com.example.springprojbackend.ingestion.IndexingService;

/** 벡터(코사인) + 키워드(ts_rank) 각 상위 20개를 RRF로 합쳐 top-8 (제안서 4.2). */
@Service
public class SearchService {

    static final int CANDIDATES = 20;
    public static final int TOP_K = 8; // 5개면 IOMUX·RTD 청크가 자리를 채워 RM 근거가 밀려난다 (EVAL.md)
    static final int MAX_PER_DOC = 2;
    static final int RRF_K = 60;
    // 보드 매뉴얼·IOMUX. 회로도는 텍스트로 뽑으면 핀 이름이 뒤섞인 덩어리라 키워드만 많이 걸려서 제외한다.
    static final String BOARD_DOCS = "^S32K312(EVB-Q172-HW|_IOMUX)";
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
        return search(query, null);
    }

    /** alt: 같은 질문의 영문 검색어(LLM 재작성). 한국어 질문으로 영문 문서·코드를 찾기 위해 함께 검색한다. */
    public List<Hit> search(String query, String alt) {
        boolean withAlt = alt != null && !alt.isBlank();
        // 임베딩 서버가 바쁠 때 타임아웃 위험을 줄이려고 두 질의를 한 번의 요청으로 임베딩한다.
        List<float[]> emb = embeddings.embed(withAlt ? List.of(query, alt) : List.of(query), "query");
        List<Hit> vector = vector(emb.getFirst());
        List<Hit> keyword = keyword(query);
        // 근거 여부는 원래 질문으로만 판단한다. 재작성 결과는 LLM이 기술 용어를 덧붙여 무관한 질문도 통과시킨다.
        // "오늘", "메뉴" 같은 일반 단어 일치는 근거로 보지 않는다. 핀·부품 이름 같은 식별자가 걸린 경우만 인정.
        List<String> ids = identifiers(query);
        boolean grounded = keyword.stream().anyMatch(h -> ids.stream().anyMatch(h.content().toLowerCase()::contains))
                || vector.stream().anyMatch(h -> h.similarity() >= minSimilarity);
        if (!grounded) return List.of();
        // 영문 재작성은 벡터·키워드 양쪽에 쓴다(한국어 "해상도"가 영문 RM의 "resolution"과 일치하도록).
        // 핀·회로 정보는 이 보드 자료가 정답이다. RTD·예제(S32K344 보드)에 밀려 후보에서 빠지지 않게 따로 찾는다.
        List<Hit> board = keyword(withAlt ? alt : query, BOARD_DOCS);
        return withAlt ? rrf(List.of(vector, keyword, vector(emb.get(1)), keyword(alt), board))
                : rrf(List.of(vector, keyword, board));
    }

    /** "PTA0는" → "pta0". 영문+숫자가 섞이거나 '_'가 있는 단어(핀·부품·함수 이름). */
    static List<String> identifiers(String q) {
        List<String> out = new ArrayList<>();
        Matcher m = ASCII_WORD.matcher(q.toLowerCase());
        while (m.find()) {
            String w = m.group();
            if (isChipName(w)) continue;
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
        return vector(embeddings.embed(List.of(query), "query").getFirst());
    }

    private List<Hit> vector(float[] embedding) {
        String vec = IndexingService.toVector(embedding);
        return jdbc.sql(SELECT + ", 1 - (c.embedding <=> ?::vector) AS sim" + JOIN
                        + "ORDER BY c.embedding <=> ?::vector LIMIT " + CANDIDATES)
                .params(vec, vec)
                .query((rs, i) -> new Hit(rs.getLong(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), rs.getDouble(6)))
                .list();
    }

    private List<Hit> keyword(String query) {
        return keyword(query, "");
    }

    private List<Hit> keyword(String query, String docName) {
        String tsq = toTsQuery(query);
        return tsq.isEmpty() ? List.of() : jdbc.sql(SELECT + JOIN
                        + "WHERE c.content_tsv @@ to_tsquery('simple', ?) AND d.name ~ ? "
                        + "ORDER BY ts_rank(c.content_tsv, to_tsquery('simple', ?)) DESC LIMIT " + CANDIDATES)
                .params(tsq, docName, tsq)
                .query((rs, i) -> new Hit(rs.getLong(1), rs.getString(2), rs.getString(3),
                        (Integer) rs.getObject(4), rs.getString(5), null))
                .list();
    }

    static List<Hit> rrf(List<Hit> vector, List<Hit> keyword) {
        return rrf(List.of(vector, keyword));
    }

    static List<Hit> rrf(List<List<Hit>> lists) {
        Map<Long, Double> score = new LinkedHashMap<>();
        Map<Long, Hit> byId = new LinkedHashMap<>();
        for (var list : lists) {
            for (int rank = 0; rank < list.size(); rank++) {
                Hit h = list.get(rank);
                score.merge(h.chunkId(), 1.0 / (RRF_K + rank + 1), Double::sum);
                byId.merge(h.chunkId(), h, (a, b) -> a.similarity() != null ? a : b);
            }
        }
        List<Hit> sorted = new ArrayList<>(byId.values());
        sorted.sort(Comparator.comparingDouble((Hit h) -> score.get(h.chunkId())).reversed());
        // 같은 내용(예: sample.c와 그걸 압축한 sample.zip)이나 한 문서가 top-k를 독차지하지 않게 한다.
        List<Hit> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, Integer> perDoc = new HashMap<>();
        for (Hit h : sorted) {
            if (out.size() == TOP_K) break;
            if (!seen.add(h.content().strip())) continue;
            if (perDoc.merge(h.documentName(), 1, Integer::sum) > MAX_PER_DOC) continue;
            out.add(h);
        }
        return out;
    }

    /** 칩 이름(S32K312, S32K3XX...)은 거의 모든 질문과 문서(IOMUX 엑셀의 모든 행)에 있어 검색어로서 변별력이 없다. */
    static boolean isChipName(String w) {
        return w.startsWith("s32k");
    }

    /** "PTA0는 뭐야" → "pta0는 | 뭐야 | pta0" (plainto_tsquery는 AND라 자연어 질문엔 너무 엄격하다). 조사가 붙은 식별자도 찾도록 추가. */
    static String toTsQuery(String q) {
        var words = new java.util.LinkedHashSet<String>();
        Matcher m = WORD.matcher(q);
        while (m.find()) {
            String w = m.group().toLowerCase();
            if (!isChipName(w)) words.add(w);
        }
        words.addAll(identifiers(q));
        return String.join(" | ", words);
    }
}
