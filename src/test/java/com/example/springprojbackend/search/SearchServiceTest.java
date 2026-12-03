package com.example.springprojbackend.search;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

import com.example.springprojbackend.embedding.EmbeddingClient;
import com.example.springprojbackend.ingestion.IndexingService;

// 로컬/CI의 pgvector DB 필요. 임베딩은 가짜: 첫 차원 값으로 방향을 정한다.
@SpringBootTest
class SearchServiceTest {

    static float[] queryVec = unit(0);

    @TestConfiguration
    static class Fake {
        @Bean @Primary
        EmbeddingClient fake() { return (texts, type) -> texts.stream().map(t -> queryVec).toList(); }
    }

    static float[] unit(int axis) {
        float[] v = new float[1024];
        v[axis] = 1f;
        return v;
    }

    @Autowired SearchService search;
    @Autowired JdbcClient jdbc;

    @BeforeEach
    void seed() {
        jdbc.sql("DELETE FROM document").update();
        long doc = jdbc.sql("INSERT INTO document(name, content_hash, index_version) VALUES ('t.pdf','h',1) RETURNING id")
                .query(Long.class).single();
        insert(doc, "LED는 PTA0 핀에 연결된다", unit(1));
        insert(doc, "ADC는 12비트 해상도를 지원한다", unit(2));
    }

    private void insert(long doc, String text, float[] v) {
        jdbc.sql("INSERT INTO document_chunk(document_id, content, section, page, embedding, content_tsv) "
                        + "VALUES (?,?,'1 보드',7,?::vector,to_tsvector('simple',?))")
                .params(doc, text, IndexingService.toVector(v), text).update();
    }

    @Test
    void keywordMatchFindsExactPinNameEvenWhenVectorIsFar() {
        queryVec = unit(5); // 어떤 청크와도 직교 → 유사도 0
        var hits = search.search("PTA0");
        assertTrue(hits.getFirst().content().contains("PTA0"), "키워드 일치 청크가 1위");
        assertEquals(7, hits.getFirst().page());
    }

    @Test
    void returnsEmptyWhenNeitherVectorNorKeywordMatches() {
        queryVec = unit(5);
        assertTrue(search.search("zzzz").isEmpty());
    }

    @Test
    void commonWordKeywordMatchAloneIsNotGrounding() {
        queryVec = unit(5);
        assertTrue(search.search("LED는 뭐야").isEmpty(), "일반 단어만 일치하면 차단");
        assertFalse(search.search("PTA0는 뭐야").isEmpty(), "식별자가 일치하면 통과");
    }

    @Test
    void identifiersKeepOnlyPinLikeWords() {
        assertEquals(List.of("pta0", "dio_flipchannel", "sr04"),
                SearchService.identifiers("PTA0는 LED Dio_FlipChannel 오늘 HC-SR04로 12비트"));
    }

    @Test
    void vectorHitAboveThresholdIsReturned() {
        queryVec = unit(2);
        var hits = search.search("zzzz");
        assertEquals(1, hits.stream().filter(h -> h.content().contains("ADC")).count());
    }

    @Test
    void rrfRanksChunkFoundByBothListsFirst() {
        var a = new Hit(1, "d", null, null, "a", 0.9);
        var b = new Hit(2, "d", null, null, "b", 0.8);
        var bKw = new Hit(2, "d", null, null, "b", null);
        assertEquals(2, SearchService.rrf(List.of(a, b), List.of(bKw)).getFirst().chunkId());
    }

    @Test
    void tsQueryOrsWordsAndStripsSymbols() {
        assertEquals("pta0 | 핀이 | 뭐야", SearchService.toTsQuery("PTA0 핀이 뭐야?!"));
        assertEquals("", SearchService.toTsQuery("?!"));
        assertEquals("pta0는 | 뭐야 | pta0", SearchService.toTsQuery("PTA0는 뭐야"));
        assertEquals("adc | 해상도는", SearchService.toTsQuery("S32K312의 ADC 해상도는"), "칩 이름은 검색어에서 뺀다");
    }

    @Test
    void rrfDropsDuplicateContentAndCapsChunksPerDocument() {
        Hit a1 = new Hit(1, "sample.c", null, null, "LED 토글", 0.9);
        Hit dup = new Hit(2, "sample.zip", null, null, "LED 토글 ", 0.9);
        Hit a2 = new Hit(3, "sample.c", null, null, "둘째", 0.8);
        Hit a3 = new Hit(4, "sample.c", null, null, "셋째", 0.7);
        Hit b = new Hit(5, "main.c", null, null, "Dio_WriteChannel", 0.6);
        var out = SearchService.rrf(List.of(List.of(a1, dup, a2, a3, b)));
        assertEquals(List.of(1L, 3L, 5L), out.stream().map(Hit::chunkId).toList());
    }

    @Test
    void boardDocIsFoundEvenWhenOtherDocsFillKeywordCandidates() {
        long rtd = jdbc.sql("INSERT INTO document(name, content_hash, index_version) VALUES ('RTD_DIO_UM.pdf','h',1) RETURNING id")
                .query(Long.class).single();
        for (int i = 0; i < SearchService.CANDIDATES + 5; i++) insert(rtd, "LED LED LED toggle " + i, unit(1));
        long board = jdbc.sql("INSERT INTO document(name, content_hash, index_version) VALUES ('S32K312EVB-Q172-HW-UM.pdf','h',1) RETURNING id")
                .query(Long.class).single();
        insert(board, "User LED Indicators RGBLED0_RED PTA29 Red Active High " + "x ".repeat(300), unit(3));
        queryVec = unit(1); // 벡터로는 RTD 청크만 가깝다

        var hits = search.search("RED LED 토글");
        assertTrue(hits.stream().anyMatch(h -> h.documentName().startsWith("S32K312EVB")), "보드 자료가 결과에 포함");
    }
}
