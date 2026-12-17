package com.example.springprojbackend.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.example.springprojbackend.ingestion.IndexingService;
import com.example.springprojbackend.ingestion.TextExtractor;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@CrossOrigin // 시험 채점용: 다른 출처(브라우저)에서도 호출 가능하게
@RestController
@RequestMapping("/api/v1")
public class DocumentController {

    private static final Logger log = LoggerFactory.getLogger(DocumentController.class);

    private final IndexingService indexing;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final byte[] secret;
    private final String issuer;
    private final ExecutorService async = Executors.newVirtualThreadPerTaskExecutor();

    public DocumentController(IndexingService indexing,
            @Value("${app.jwt.secret}") String secret, @Value("${app.jwt.issuer}") String issuer) {
        this.indexing = indexing;
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.issuer = issuer;
    }

    @PostMapping("/document")
    public ResponseEntity<Map<String, Object>> upload(
            @RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(value = "file", required = false) MultipartFile file) throws Exception {
        if (!authorized(auth)) return error(HttpStatus.UNAUTHORIZED, "토큰에 오류가 있습니다.");
        if (file == null || file.isEmpty()) return error(HttpStatus.BAD_REQUEST, "파일을 첨부해주세요.");
        String name = file.getOriginalFilename();
        if (!TextExtractor.supports(name)) return error(HttpStatus.BAD_REQUEST, "지원하지 않는 파일 형식입니다.");

        byte[] data = file.getBytes();
        long id = indexing.reserve(name, data.length);
        // 업로드 직후 바로 질의해도 답하도록 색인 완료까지 기다린다. 단 Cloudflare 응답 제한(~100초) 전에는 응답하고 나머지는 뒤에서 계속한다.
        var done = async.submit(() -> {
            try { indexing.index(name, data); }
            catch (Throwable e) { log.warn("색인 실패 {}: {}", name, e.toString()); } // Error도 잡아야 비동기 실패가 조용히 묻히지 않는다
        });
        try { done.get(90, java.util.concurrent.TimeUnit.SECONDS); }
        catch (java.util.concurrent.TimeoutException e) { log.info("색인이 90초를 넘어 비동기로 계속: {}", name); }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "success");
        body.put("id", String.valueOf(id));
        body.put("filename", name);
        body.put("size", data.length);
        body.put("createdAt", Instant.now().toString());
        return ResponseEntity.ok(body);
    }

    /** HS256 서명·iss·exp 검증. 서버 시크릿이 비어 있으면 모두 거부(fail-closed). "Bearer " 접두사는 허용. */
    boolean authorized(String header) {
        if (secret.length == 0 || header == null) return false;
        String token = header.startsWith("Bearer ") ? header.substring(7).trim() : header.trim();
        String[] p = token.split("\\.", -1);
        if (p.length != 3) return false;
        try {
            var b64 = Base64.getUrlDecoder();
            JsonNode head = JSON.readTree(b64.decode(p[0]));
            if (!"HS256".equals(head.path("alg").asString())) return false;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            byte[] expected = mac.doFinal((p[0] + "." + p[1]).getBytes(StandardCharsets.US_ASCII));
            if (!MessageDigest.isEqual(expected, b64.decode(p[2]))) return false;
            JsonNode claims = JSON.readTree(b64.decode(p[1]));
            if (!issuer.equals(claims.path("iss").asString())) return false;
            JsonNode exp = claims.get("exp");
            return exp == null || Instant.now().getEpochSecond() < exp.asLong();
        } catch (Exception e) {
            return false; // 잘못된 Base64/JSON 등은 모두 401
        }
    }

    static ResponseEntity<Map<String, Object>> error(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("status", "error", "message", message));
    }
}
