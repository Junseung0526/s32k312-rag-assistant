package com.example.springprojbackend.chat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.springprojbackend.llm.LlmClient;
import com.example.springprojbackend.search.Hit;
import com.example.springprojbackend.search.SearchService;

class RagServiceTest {

    SearchService search = mock(SearchService.class);
    LlmClient llm = mock(LlmClient.class);
    ConversationLog log = mock(ConversationLog.class);
    RagService rag = new RagService(search, llm, log);

    @Test
    void noHitsDoesNotCallLlm() {
        when(search.search("q")).thenReturn(List.of());
        assertEquals(RagService.NOT_FOUND, rag.answer("q"));
        verifyNoInteractions(llm);
        verify(log).save(eq("q"), eq(RagService.NOT_FOUND), any());
    }

    @Test
    void hitsArePutIntoPromptWithSource() {
        when(search.search("q")).thenReturn(List.of(new Hit(1, "HW-UM.pdf", "3 LED", 12, "RED LED는 PTE21", 0.9)));
        when(llm.chat(any())).thenReturn("답변");
        assertEquals("답변", rag.answer("q"));
        verify(llm).chat(argThat(m -> m.getLast().content().contains("HW-UM.pdf, p.12, 3 LED")
                && m.getLast().content().contains("RED LED는 PTE21")));
    }
}
