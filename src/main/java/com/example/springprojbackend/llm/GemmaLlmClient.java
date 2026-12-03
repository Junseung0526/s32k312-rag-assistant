package com.example.springprojbackend.llm;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** LiteLLM(OpenAI 호환) 호출. 429/502/503만 최대 2회 재시도, 401/403·타임아웃은 즉시 실패 (제안서 6장). */
@Component
public class GemmaLlmClient implements LlmClient {

    private static final int MAX_RETRY = 2;

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Response(List<Choice> choices) {
        @JsonIgnoreProperties(ignoreUnknown = true)
        record Choice(Msg message) {}
        @JsonIgnoreProperties(ignoreUnknown = true)
        record Msg(String content) {}
    }

    private final RestClient http;
    private final String model;

    public GemmaLlmClient(@Value("${app.llm.base-url}") String baseUrl,
                          @Value("${app.llm.api-key}") String apiKey,
                          @Value("${app.llm.model}") String model,
                          @Value("${app.llm.timeout}") Duration timeout) {
        var factory = new JdkClientHttpRequestFactory(java.net.http.HttpClient.newBuilder().connectTimeout(timeout).build());
        factory.setReadTimeout(timeout);
        this.http = RestClient.builder().baseUrl(baseUrl).requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + apiKey).build();
        this.model = model;
    }

    @Override
    public String chat(List<Message> messages) {
        // temperature 0: 같은 질문에 같은 검색어·답이 나와야 근거가 흔들리지 않는다 (기본값이면 매번 다른 근거를 고른다).
        var body = Map.of("model", model, "messages", messages, "temperature", 0);
        for (int attempt = 0; ; attempt++) {
            try {
                Response r = http.post().uri("/v1/chat/completions").body(body).retrieve().body(Response.class);
                if (r == null || r.choices() == null || r.choices().isEmpty() || r.choices().getFirst().message() == null
                        || r.choices().getFirst().message().content() == null) {
                    throw new IllegalStateException("LLM 응답이 비어 있습니다.");
                }
                return r.choices().getFirst().message().content();
            } catch (HttpStatusCodeException e) {
                int c = e.getStatusCode().value();
                if (attempt >= MAX_RETRY || !(c == 429 || c == 502 || c == 503)) throw e;
                sleep(500L * (attempt + 1));
            } catch (ResourceAccessException e) {
                if (attempt >= MAX_RETRY || e.getCause() instanceof java.net.http.HttpTimeoutException
                        || "Request cancelled".equals(e.getCause() == null ? null : e.getCause().getMessage())) throw e;
                sleep(1000L * (attempt + 1));
            }
        }
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
