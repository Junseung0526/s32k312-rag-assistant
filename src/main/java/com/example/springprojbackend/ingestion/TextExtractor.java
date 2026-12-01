package com.example.springprojbackend.ingestion;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipInputStream;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

/** 파일을 (page, text) 목록으로 변환한다. PDF 외에는 page=null. */
@Component
public class TextExtractor {

    public record Page(Integer page, String text) {
        // PostgreSQL text는 NUL(0x00)을 받지 않는다 (회로도 PDF 등에서 섞여 나옴).
        public Page { text = text.replace("\u0000", ""); }
    }

    private static final String TEXT_EXT = ".*\\.(md|txt|c|h|cpp|hpp|s|ld|json|xml|yaml|yml|arxml)$";
    private static final long ZIP_LIMIT = 20L << 20; // zip bomb 방지: 풀린 총량 20MB

    public static boolean supports(String filename) {
        String n = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        return n.endsWith(".pdf") || n.endsWith(".xlsx") || n.endsWith(".zip") || n.matches(TEXT_EXT);
    }

    public List<Page> extract(String filename, byte[] data) throws IOException {
        String n = filename.toLowerCase(Locale.ROOT);
        if (n.endsWith(".pdf")) return pdf(data);
        if (n.endsWith(".xlsx")) return xlsx(data);
        if (n.endsWith(".zip")) return zip(data);
        if (n.matches(TEXT_EXT)) return List.of(new Page(null, new String(data, StandardCharsets.UTF_8)));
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

    /** 표는 "헤더: 값" 형태로 풀어 핀·주소 키워드 검색이 되게 한다. 시트 이름이 절 제목. */
    private List<Page> xlsx(byte[] data) throws IOException {
        DataFormatter fmt = new DataFormatter();
        StringBuilder sb = new StringBuilder();
        try (Workbook wb = WorkbookFactory.create(new ByteArrayInputStream(data))) {
            for (Sheet sheet : wb) {
                sb.append("## ").append(sheet.getSheetName()).append('\n');
                List<String> header = null;
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (int c = 0; c < row.getLastCellNum(); c++) {
                        cells.add(fmt.formatCellValue(row.getCell(c)).strip());
                    }
                    if (cells.stream().allMatch(String::isEmpty)) continue;
                    if (header == null) { header = cells; continue; }
                    StringBuilder line = new StringBuilder();
                    for (int c = 0; c < cells.size(); c++) {
                        if (cells.get(c).isEmpty()) continue;
                        String h = c < header.size() && !header.get(c).isEmpty() ? header.get(c) : "col" + c;
                        line.append(line.isEmpty() ? "" : ", ").append(h).append(": ").append(cells.get(c));
                    }
                    if (!line.isEmpty()) sb.append(line).append('\n');
                }
            }
        }
        return List.of(new Page(null, sb.toString()));
    }

    private List<Page> zip(byte[] data) throws IOException {
        List<Page> out = new ArrayList<>();
        long total = 0;
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(data))) {
            var e = zis.getNextEntry();
            for (; e != null; e = zis.getNextEntry()) {
                String name = e.getName();
                if (e.isDirectory() || name.contains("..") || !name.toLowerCase(Locale.ROOT).matches(TEXT_EXT)) continue;
                byte[] bytes = zis.readNBytes((int) Math.min(ZIP_LIMIT - total + 1, Integer.MAX_VALUE));
                total += bytes.length;
                if (total > ZIP_LIMIT) throw new IllegalArgumentException("압축 해제 크기가 너무 큽니다.");
                out.add(new Page(null, "## " + name + "\n" + new String(bytes, StandardCharsets.UTF_8)));
            }
        }
        if (out.isEmpty()) throw new IllegalArgumentException("zip에 지원하는 파일이 없습니다.");
        return out;
    }
}
