package com.example.springprojbackend.ingestion;

import static org.junit.jupiter.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class TextExtractorTest {
    TextExtractor x = new TextExtractor();

    @Test
    void xlsxRowsBecomeHeaderValueLines() throws Exception {
        var out = new ByteArrayOutputStream();
        try (var wb = new XSSFWorkbook()) {
            var s = wb.createSheet("IOMUX");
            s.createRow(0).createCell(0).setCellValue("Pin");
            s.getRow(0).createCell(1).setCellValue("ALT");
            s.createRow(1).createCell(0).setCellValue("PTA0");
            s.getRow(1).createCell(1).setCellValue("GPIO");
            wb.write(out);
        }
        String t = x.extract("m.xlsx", out.toByteArray()).getFirst().text();
        assertTrue(t.contains("## IOMUX"));
        assertTrue(t.contains("Pin: PTA0, ALT: GPIO"));
    }

    @Test
    void zipExtractsSupportedFilesOnly() throws Exception {
        var out = new ByteArrayOutputStream();
        try (var z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("src/main.c")); z.write("int main(){}".getBytes()); z.closeEntry();
            z.putNextEntry(new ZipEntry("a.bin")); z.write(1); z.closeEntry();
            z.putNextEntry(new ZipEntry("../evil.c")); z.write("x".getBytes()); z.closeEntry();
        }
        var pages = x.extract("code.zip", out.toByteArray());
        assertEquals(1, pages.size());
        assertTrue(pages.getFirst().text().startsWith("## src/main.c"));
    }

    @Test
    void emptyZipAndUnknownTypeAreRejected() throws Exception {
        var out = new ByteArrayOutputStream();
        new ZipOutputStream(out).close();
        assertThrows(IllegalArgumentException.class, () -> x.extract("e.zip", out.toByteArray()));
        assertThrows(IllegalArgumentException.class, () -> x.extract("a.exe", new byte[1]));
    }

    @Test
    void textFilesPassThrough() throws Exception {
        assertEquals("hi", x.extract("a.c", "hi".getBytes()).getFirst().text());
    }

    @Test
    void nulCharactersAreStripped() {
        assertEquals("ab", new TextExtractor.Page(1, "a\u0000b").text());
    }
}
