package com.example.springprojbackend.embedding;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;

@Component
public class QwenEmbeddingClient implements EmbeddingClient {

    private static final int BATCH = 2;
    private static final int MAX_RETRY = 2;
    private static final int PARALLEL = 4; // 서버가 병렬 요청을 처리하므로 색인 속도를 위해 동시 호출

    private final RestClient queryHttp;
    private final RestClient documentHttp;
    private final String url;

    @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
    record Response(List<Item> data) {
        @com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
        record Item(int index, List<Double> embedding) {}
    }

    public QwenEmbeddingClient(@Value("${app.embedding.url}") String url,
                               @Value("${app.embedding.timeout}") Duration timeout,
                               @Value("${app.embedding.document-timeout}") Duration documentTimeout) {
        this.url = url;
        this.queryHttp = client(timeout);
        this.documentHttp = client(documentTimeout);
    }

    private static RestClient client(Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        return RestClient.builder().requestFactory(factory).build();
    }

    @Override
    public List<float[]> embed(List<String> texts, String type) {
        var gate = new java.util.concurrent.Semaphore(PARALLEL);
        try (var pool = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            List<java.util.concurrent.Future<List<float[]>>> futures = new ArrayList<>();
            for (int i = 0; i < texts.size(); i += BATCH) {
                var batch = texts.subList(i, Math.min(i + BATCH, texts.size()));
                futures.add(pool.submit(() -> {
                    gate.acquire();
                    try { return call(batch, type); } finally { gate.release(); }
                }));
            }
            List<float[]> out = new ArrayList<>(texts.size());
            for (var f : futures) out.addAll(f.get());
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof RuntimeException r ? r : new IllegalStateException(e.getCause());
        }
    }

    private List<float[]> call(List<String> batch, String type) {
        for (int attempt = 0; ; attempt++) {
            try {
                Response r = ("document".equals(type) ? documentHttp : queryHttp).post().uri(url)
                        .body(Map.of("input", batch, "type", type))
                        .retrieve().body(Response.class);
                if (r == null || r.data() == null || r.data().size() != batch.size()) {
                    throw new IllegalStateException("임베딩 응답 개수가 요청과 다릅니다.");
                }
                return r.data().stream()
                        .sorted((a, b) -> Integer.compare(a.index(), b.index()))
                        .map(it -> toArray(it.embedding())).toList();
            } catch (HttpStatusCodeException e) {
                if (attempt >= MAX_RETRY || !retryable(e.getStatusCode())) throw e;
                sleep(500L * (attempt + 1));
            } catch (org.springframework.web.client.ResourceAccessException e) {
                // 서버가 과부하로 연결을 끊은 경우만 재시도, 타임아웃은 즉시 실패
                if (attempt >= MAX_RETRY || e.getCause() instanceof java.net.http.HttpTimeoutException) throw e;
                sleep(1000L * (attempt + 1));
            }
        }
    }

    // 429/502/503만 재시도, 401/403 등은 즉시 실패 (제안서 6장)
    private static boolean retryable(HttpStatusCode s) {
        int c = s.value();
        return c == 429 || c == 502 || c == 503;
    }

    private static float[] toArray(List<Double> l) {
        float[] f = new float[l.size()];
        for (int i = 0; i < f.length; i++) f[i] = l.get(i).floatValue();
        return f;
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
