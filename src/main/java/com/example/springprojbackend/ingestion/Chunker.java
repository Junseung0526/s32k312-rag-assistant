package com.example.springprojbackend.ingestion;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

/** 정제 → 절 단위 분할 → 800자 초과 시 100자 overlap 재분할 (제안서 4.1). */
@Component
public class Chunker {

    static final int MAX = 800;
    static final int OVERLAP = 100;
    private static final Pattern HEADING = Pattern.compile("^(\\d+(\\.\\d+)*\\.?\\s+\\S.{0,80}|#{1,6}\\s+.+)$");
    private static final Pattern TOC_LINE = Pattern.compile(".*\\.{5,}.*"); // 목차의 점선 줄
    static final int MIN_CHUNK = 20;
    // NXP 문서 바닥글: 문서 제목 | ... 법적 고지 ... "Page N of M" (줄바꿈이 섞여 한 줄 규칙으로는 안 잡힌다)
    private static final Pattern NXP_FOOTER = Pattern.compile(
            "(?is)(\\S+\\s*\\|\\s*\\S+\\s*-\\s*[^\\n]{0,60}\\s*)?all information provided in this document is subject to legal disclaimers.*?page\\s+\\d+\\s+of\\s+\\d+");
    private static final Pattern PAGE_NO = Pattern.compile("^\\s*(page\\s*)?\\d{1,4}\\s*$", Pattern.CASE_INSENSITIVE);

    public List<Chunk> chunk(List<TextExtractor.Page> pages) {
        // 3페이지 이상에 반복되는 첫/끝 줄은 머리글·바닥글로 보고 제거
        var repeated = pages.size() < 3 ? java.util.Set.<String>of()
                : pages.stream().flatMap(p -> edgeLines(p.text()).stream().distinct())
                        .collect(Collectors.groupingBy(l -> l, Collectors.counting()))
                        .entrySet().stream().filter(e -> e.getValue() >= Math.max(3, pages.size() / 2))
                        .map(Map.Entry::getKey).collect(Collectors.toSet());

        List<Chunk> out = new ArrayList<>();
        String section = null;
        StringBuilder buf = new StringBuilder();
        Integer bufPage = null;
        for (var page : pages) {
            for (String raw : NXP_FOOTER.matcher(page.text()).replaceAll("").split("\\R")) {
                String line = raw.strip();
                if (line.isEmpty() || PAGE_NO.matcher(line).matches() || TOC_LINE.matcher(line).matches() || repeated.contains(line)) continue;
                if (HEADING.matcher(line).matches()) {
                    flush(out, section, bufPage, buf);
                    section = line.replaceFirst("^#+\\s*", "");
                    bufPage = null;
                    continue;
                }
                if (bufPage == null) bufPage = page.page();
                buf.append(line).append('\n');
            }
        }
        flush(out, section, bufPage, buf);
        return out;
    }

    private static List<String> edgeLines(String text) {
        List<String> lines = text.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        return lines.isEmpty() ? List.of() : List.of(lines.getFirst(), lines.getLast());
    }

    private static void flush(List<Chunk> out, String section, Integer page, StringBuilder buf) {
        String text = buf.toString().strip();
        buf.setLength(0);
        if (text.length() < MIN_CHUNK) return;
        for (int start = 0; start < text.length(); start += MAX - OVERLAP) {
            int end = Math.min(start + MAX, text.length());
            out.add(new Chunk(section, page, text.substring(start, end)));
            if (end == text.length()) break;
        }
    }
}
