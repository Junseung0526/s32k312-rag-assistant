package com.example.springprojbackend.ingestion;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/** 파일을 (page, text) 목록으로 변환한다. PDF 외에는 page=null 한 덩어리. */
@Component
public class TextExtractor {

    public record Page(Integer page, String text) {}

    // shortcut: zip 업로드는 아직 미지원, API 단계(3~4주차)에서 추가
    public List<Page> extract(String filename, byte[] data) throws IOException {
        String ext = filename.toLowerCase(Locale.ROOT);
        if (ext.endsWith(".pdf")) return pdf(data);
        if (ext.matches(".*\\.(md|txt|c|h|cpp|hpp|s|ld|json|xml|yaml|yml)$")) {
            return List.of(new Page(null, new String(data, java.nio.charset.StandardCharsets.UTF_8)));
        }
        throw new IllegalArgumentException("지원하지 않는 파일 형식입니다: " + filename);
    }

    private List<Page> pdf(byte[] data) throws IOException {
        try (PDDocument doc = Loader.loadPDF(data)) {
            PDFTextStripper s = new PDFTextStripper();
            List<Page> pages = new ArrayList<>();
            for (int p = 1; p <= doc.getNumberOfPages(); p++) {
                s.setStartPage(p);
                s.setEndPage(p);
                pages.add(new Page(p, s.getText(doc)));
            }
            return pages;
        }
    }
}
