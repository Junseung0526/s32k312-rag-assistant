package com.example.springprojbackend.ingestion;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;

import org.junit.jupiter.api.Test;

class ChunkerTest {
    private final Chunker chunker = new Chunker();

    @Test
    void splitsBySectionAndKeepsPage() {
        var pages = List.of(new TextExtractor.Page(3, "1.1 GPIO\nPTA0 is the red LED pin\n12\n2 ADC\nADC resolution is 12-bit"));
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
                new TextExtractor.Page(1, "NXP Confidential\nalpha alpha alpha alpha alpha\nFooter X"),
                new TextExtractor.Page(2, "NXP Confidential\nbeta beta beta beta beta beta\nFooter X"),
                new TextExtractor.Page(3, "NXP Confidential\ngamma gamma gamma gamma gamma\nFooter X"));
        var all = chunker.chunk(pages).stream().map(Chunk::content).reduce("", String::concat);
        assertFalse(all.contains("Confidential"));
        assertTrue(all.contains("beta"));
    }

    @Test
    void dropsTocDotLeadersAndTinyChunks() {
        var pages = List.of(new TextExtractor.Page(2, "1 Contents\n2 Intro ........ 4\n3 Pins\nPTA0 is the red LED pin on the board\n4 Tiny\nab"));
        var all = chunker.chunk(pages);
        assertTrue(all.stream().noneMatch(c -> c.content().contains("....")));
        assertTrue(all.stream().noneMatch(c -> c.content().length() < Chunker.MIN_CHUNK));
        assertTrue(all.stream().anyMatch(c -> c.content().contains("PTA0")));
    }

    @Test
    void removesNxpLegalFooter() {
        var page = "1 LED\nRED LED is connected to PTE21 pin\nS32K312EVB-Q172 | S32K312EVBQ172ND - Hardware User Manual S32K312EVB-Q172 S32K312EVBQ172ND\n"
                + "All Information provided in this document is subject to legal disclaimers\n© NXP B.V. 2020. All rights reserved HWUM NXP Semiconductors\nREV A3 – 02/2024  Page 18 of 25";
        var all = chunker.chunk(List.of(new TextExtractor.Page(18, page))).getFirst().content();
        assertTrue(all.contains("PTE21"));
        assertFalse(all.contains("legal disclaimers"));
        assertFalse(all.contains("Page 18"));
    }
}
