package com.example.springprojbackend.ingestion;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

class ChunkerTest {
    private final Chunker chunker = new Chunker();

    @Test
    void splitsBySectionAndKeepsPage() {
        var pages = List.of(new TextExtractor.Page(3, "1.1 GPIO\nPTA0 is LED\n12\n2 ADC\n12-bit"));
        var chunks = chunker.chunk(pages);
        assertEquals(2, chunks.size());
        assertEquals("1.1 GPIO", chunks.get(0).section());
        assertEquals(3, chunks.get(0).page());
        assertTrue(chunks.get(0).content().contains("PTA0"));
        assertFalse(chunks.get(0).content().contains("\n12"), "페이지 번호는 제거");
    }

    @Test
    void longTextIsSplitWithOverlap() {
        var chunks = chunker.chunk(List.of(new TextExtractor.Page(null, "x".repeat(2000))));
        assertEquals(3, chunks.size());
        assertTrue(chunks.stream().allMatch(c -> c.content().length() <= Chunker.MAX));
    }

    @Test
    void removesRepeatedHeaderFooter() {
        var pages = List.of(
                new TextExtractor.Page(1, "NXP Confidential\nalpha\nFooter X"),
                new TextExtractor.Page(2, "NXP Confidential\nbeta\nFooter X"),
                new TextExtractor.Page(3, "NXP Confidential\ngamma\nFooter X"));
        var all = chunker.chunk(pages).stream().map(Chunk::content).reduce("", String::concat);
        assertFalse(all.contains("Confidential"));
        assertTrue(all.contains("beta"));
    }
}
