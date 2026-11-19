package com.example.springprojbackend.ingestion;

import java.io.IOException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.springprojbackend.embedding.EmbeddingClient;

@Service
public class IndexingService {

    /** 청킹·정제 규칙을 바꾸면 올려서 전체 재색인을 유도한다. */
    static final int INDEX_VERSION = 3;

    public record Result(long documentId, boolean skipped, int chunks) {}

    private final TextExtractor extractor;
    private final Chunker chunker;
    private final EmbeddingClient embeddings;
    private final JdbcClient jdbc;
    private final TransactionTemplate tx;

    public IndexingService(TextExtractor extractor, Chunker chunker, EmbeddingClient embeddings,
                           JdbcClient jdbc, TransactionTemplate tx) {
        this.extractor = extractor;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    /** 업로드 응답에 쓸 id를 즉시 확보한다. 이미 있는 문서는 건드리지 않는다(스킵 판단 유지). */
    public long reserve(String name, long size) {
        return jdbc.sql("INSERT INTO document(name, content_hash, index_version, size) VALUES (?, '', 0, ?) "
                        + "ON CONFLICT (name) DO UPDATE SET name = EXCLUDED.name RETURNING id")
                .params(name, size).query(Long.class).single();
    }

    public Result index(String name, byte[] data) throws IOException {
        String hash = sha256(data);
        Optional<Existing> prev = jdbc.sql("SELECT id, content_hash, index_version FROM document WHERE name = ?")
                .param(name).query((rs, i) -> new Existing(rs.getLong(1), rs.getString(2), rs.getInt(3))).optional();
        if (prev.isPresent() && prev.get().hash().equals(hash) && prev.get().version() == INDEX_VERSION) {
            return new Result(prev.get().id(), true, 0);
        }

        List<Chunk> chunks = chunker.chunk(extractor.extract(name, data));
        // 임베딩을 먼저 끝낸다: 실패해도 기존 청크는 그대로 남는다.
        List<float[]> vectors = embeddings.embed(chunks.stream().map(Chunk::embeddingText).toList(), "document");

        long id = tx.execute(s -> {
            long docId = prev.map(Existing::id).orElse(-1L);
            if (docId < 0) {
                docId = jdbc.sql("INSERT INTO document(name, content_hash, index_version, size) VALUES (?,?,?,?) RETURNING id")
                        .params(name, hash, INDEX_VERSION, data.length).query(Long.class).single();
            } else {
                jdbc.sql("UPDATE document SET content_hash=?, index_version=?, size=? WHERE id=?")
                        .params(hash, INDEX_VERSION, data.length, docId).update();
                jdbc.sql("DELETE FROM document_chunk WHERE document_id = ?").param(docId).update();
            }
            for (int i = 0; i < chunks.size(); i++) {
                Chunk c = chunks.get(i);
                jdbc.sql("INSERT INTO document_chunk(document_id, content, section, page, embedding, content_tsv) "
                                + "VALUES (?,?,?,?,?::vector, to_tsvector('simple', ?))")
                        .params(docId, c.content(), c.section(), c.page(), toVector(vectors.get(i)), c.embeddingText())
                        .update();
            }
            return docId;
        });
        return new Result(id, false, chunks.size());
    }

    private record Existing(long id, String hash, int version) {}

    public static String toVector(float[] v) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < v.length; i++) sb.append(i == 0 ? "" : ",").append(v[i]);
        return sb.append(']').toString();
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
