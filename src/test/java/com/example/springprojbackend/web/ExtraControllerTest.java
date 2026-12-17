package com.example.springprojbackend.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

// 로컬/CI의 pgvector DB 필요.
@SpringBootTest
@TestPropertySource(properties = "app.jwt.secret=" + ControllerTest.KEY)
class ExtraControllerTest {

    @Autowired WebApplicationContext ctx;
    @Autowired JdbcClient jdbc;

    @Test
    void listsAndDeletesDocumentsWithToken() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(ctx).build();
        jdbc.sql("DELETE FROM document").update();
        long id = jdbc.sql("INSERT INTO document(name, content_hash, index_version, size) VALUES ('a.md','h',1,5) RETURNING id")
                .query(Long.class).single();

        mvc.perform(get("/api/v1/about")).andExpect(status().isOk())
                .andExpect(content().json("{\"version\":\"0.1.1\",\"author name\":\"김준승\",\"author id\":\"22260018\"}", org.springframework.test.json.JsonCompareMode.STRICT));
        mvc.perform(get("/api/v1/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/api/v1/documents")).andExpect(status().isOk())
                .andExpect(jsonPath("$.documents[0].filename").value("a.md"))
                .andExpect(jsonPath("$.documents[0].chunks").value(0));
        mvc.perform(delete("/api/v1/document/" + id)).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/v1/document/" + id).header("Authorization", "Bearer " + ControllerTest.TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(String.valueOf(id)));
        mvc.perform(delete("/api/v1/document/" + id).header("Authorization", "Bearer " + ControllerTest.TOKEN))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/document/abc").header("Authorization", "Bearer " + ControllerTest.TOKEN))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value("error"));
        mvc.perform(get("/api/v1/history")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/history").param("limit", "100000").header("Authorization", "Bearer " + ControllerTest.TOKEN))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("success"));
    }
}
