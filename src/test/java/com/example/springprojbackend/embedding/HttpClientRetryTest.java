package com.example.springprojbackend.embedding;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.HttpClientErrorException;

import com.example.springprojbackend.llm.GemmaLlmClient;
import com.example.springprojbackend.llm.LlmClient;
import com.sun.net.httpserver.HttpServer;

/** 재시도 정책(429/502/503만 최대 2회, 401은 즉시 실패)을 로컬 가짜 서버로 검증한다. */
class HttpClientRetryTest {

    HttpServer server;
    AtomicInteger calls = new AtomicInteger();
    volatile String lastBody;

    String start(int... statuses) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            lastBody = new String(ex.getRequestBody().readAllBytes());
            int i = calls.getAndIncrement();
            int st = i < statuses.length ? statuses[i] : 200;
            String body = ex.getRequestURI().getPath().contains("embeddings")
                    ? "{\"model\":\"q\",\"dimension\":2,\"data\":[{\"index\":0,\"embedding\":[0.5,1.5]}]}"
                    : "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
            if (st != 200) body = "{}";
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(st, body.length());
            ex.getResponseBody().write(body.getBytes());
            ex.close();
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() { if (server != null) server.stop(0); }

    QwenEmbeddingClient embed(String base) {
        return new QwenEmbeddingClient(base + "/v1/embeddings", Duration.ofSeconds(5), Duration.ofSeconds(5));
    }

    GemmaLlmClient llm(String base) {
        return new GemmaLlmClient(base, "k", "m", Duration.ofSeconds(5));
    }

    @Test
    void embeddingRetriesOn429ThenSucceeds() throws Exception {
        var r = embed(start(429, 503)).embed(List.of("a"), "query");
        assertArrayEquals(new float[] {0.5f, 1.5f}, r.getFirst());
        assertEquals(3, calls.get());
    }

    @Test
    void embeddingDoesNotRetryOn401() throws Exception {
        var c = embed(start(401));
        assertThrows(HttpClientErrorException.class, () -> c.embed(List.of("a"), "query"));
        assertEquals(1, calls.get());
    }

    @Test
    void embeddingGivesUpAfterTwoRetries() throws Exception {
        var c = embed(start(503, 503, 503, 503));
        assertThrows(Exception.class, () -> c.embed(List.of("a"), "query"));
        assertEquals(3, calls.get());
    }

    @Test
    void llmParsesAnswerAndRetriesOn502() throws Exception {
        assertEquals("ok", llm(start(502)).chat(List.of(new LlmClient.Message("user", "hi"))));
        assertTrue(lastBody.contains("\"temperature\":0"), "같은 질문에 같은 답이 나오도록 temperature 0으로 보낸다");
        assertEquals(2, calls.get());
    }

    @Test
    void llmDoesNotRetryOn403() throws Exception {
        var c = llm(start(403));
        assertThrows(HttpClientErrorException.class, () -> c.chat(List.of(new LlmClient.Message("user", "hi"))));
        assertEquals(1, calls.get());
    }
}
