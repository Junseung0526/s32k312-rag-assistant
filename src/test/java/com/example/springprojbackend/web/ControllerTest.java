package com.example.springprojbackend.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.example.springprojbackend.chat.RagService;
import com.example.springprojbackend.ingestion.IndexingService;

class ControllerTest {

    static final String KEY = "test-secret";
    static final long FUTURE = 4_000_000_000L;

    static String jwt(String key, String alg, String iss, long exp) {
        try {
            var b64 = java.util.Base64.getUrlEncoder().withoutPadding();
            String h = b64.encodeToString(("{\"alg\":\"" + alg + "\",\"typ\":\"JWT\"}").getBytes());
            String p = b64.encodeToString(("{\"iss\":\"" + iss + "\",\"exp\":" + exp + "}").getBytes());
            var mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new javax.crypto.spec.SecretKeySpec(key.getBytes(), "HmacSHA256"));
            return h + "." + p + "." + b64.encodeToString(mac.doFinal((h + "." + p).getBytes()));
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    static final String TOKEN = jwt(KEY, "HS256", "YCAISW", FUTURE);

    IndexingService indexing = mock(IndexingService.class);
    RagService rag = mock(RagService.class);
    MockMvc mvc = MockMvcBuilders.standaloneSetup(
            new DocumentController(indexing, KEY, "YCAISW"), new QueryController(rag))
            .setControllerAdvice(new ApiExceptionHandler()).build();

    MockMultipartFile file(String name) {
        return new MockMultipartFile("file", name, "text/plain", "# t\nhello".getBytes());
    }

    @Test
    void uploadWithoutOrWrongTokenIs401() throws Exception {
        mvc.perform(multipart("/api/v1/document").file(file("a.md"))).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("토큰에 오류가 있습니다."));
        mvc.perform(multipart("/api/v1/document").file(file("a.md")).header("Authorization", "nope"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsBadSignatureIssuerExpiryAndAlg() {
        var c = new DocumentController(indexing, KEY, "YCAISW");
        org.junit.jupiter.api.Assertions.assertTrue(c.authorized(TOKEN));
        org.junit.jupiter.api.Assertions.assertFalse(c.authorized(jwt("other-key", "HS256", "YCAISW", FUTURE)));
        org.junit.jupiter.api.Assertions.assertFalse(c.authorized(jwt(KEY, "HS256", "OTHER", FUTURE)));
        org.junit.jupiter.api.Assertions.assertFalse(c.authorized(jwt(KEY, "HS256", "YCAISW", 1)));
        org.junit.jupiter.api.Assertions.assertFalse(c.authorized(jwt(KEY, "none", "YCAISW", FUTURE)));
        org.junit.jupiter.api.Assertions.assertFalse(c.authorized("a.b"));
        org.junit.jupiter.api.Assertions.assertFalse(c.authorized("!!.@@.##"));
    }

    @Test
    void blankServerTokenRejectsEverything() throws Exception {
        var m = MockMvcBuilders.standaloneSetup(new DocumentController(indexing, "", "YCAISW")).build();
        m.perform(multipart("/api/v1/document").file(file("a.md")).header("Authorization", ""))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void uploadWithoutFileIs400() throws Exception {
        mvc.perform(multipart("/api/v1/document").header("Authorization", TOKEN))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("파일을 첨부해주세요."));
    }

    @Test
    void unsupportedTypeIs400() throws Exception {
        mvc.perform(multipart("/api/v1/document").file(file("a.exe")).header("Authorization", TOKEN))
                .andExpect(status().isBadRequest());
    }

    @Test
    void uploadSucceedsAndIndexesAsync() throws Exception {
        when(indexing.reserve(eq("a.md"), anyLong())).thenReturn(42L);
        mvc.perform(multipart("/api/v1/document").file(file("a.md")).header("Authorization", "Bearer " + TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$.id").value("42")).andExpect(jsonPath("$.filename").value("a.md"))
                .andExpect(jsonPath("$.size").value(9)).andExpect(jsonPath("$.createdAt").exists());
        verify(indexing, timeout(2000)).index(eq("a.md"), any());
    }

    @Test
    void tooLargeMapsTo413() {
        var r = new ApiExceptionHandler().tooLarge();
        org.junit.jupiter.api.Assertions.assertEquals(413, r.getStatusCode().value());
    }

    @Test
    void querySuccess() throws Exception {
        when(rag.answer("hi")).thenReturn("답");
        mvc.perform(get("/api/v1/query").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"hi\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("success"))
                .andExpect(jsonPath("$.content").value("답"));
    }

    @Test
    void queryAcceptsQueryParamWhenBodyMissing() throws Exception {
        when(rag.answer("hi")).thenReturn("답");
        mvc.perform(get("/api/v1/query").param("query", "hi"))
                .andExpect(jsonPath("$.status").value("success")).andExpect(jsonPath("$.content").value("답"));
    }

    @Test
    void malformedJsonReturns200Fail() throws Exception {
        mvc.perform(get("/api/v1/query").contentType(MediaType.APPLICATION_JSON).content("{query"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("fail"))
                .andExpect(jsonPath("$.content").value("내부에서 처리하지 못했습니다."));
    }

    @Test
    void queryFailureAndBlankReturnFailStatus() throws Exception {
        when(rag.answer("boom")).thenThrow(new IllegalStateException("x"));
        mvc.perform(get("/api/v1/query").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\"boom\"}"))
                .andExpect(jsonPath("$.status").value("fail")).andExpect(jsonPath("$.content").value("내부에서 처리하지 못했습니다."));
        mvc.perform(get("/api/v1/query").contentType(MediaType.APPLICATION_JSON).content("{\"query\":\" \"}"))
                .andExpect(jsonPath("$.status").value("fail"));
    }
}
