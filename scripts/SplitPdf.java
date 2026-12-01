import java.io.File;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.multipdf.PageExtractor;

/**
 * 큰 PDF에서 필요한 페이지 범위만 잘라 별도 PDF로 저장한다 (5,000쪽 레퍼런스 매뉴얼을 장 단위로 색인하기 위해).
 * 사용법: java -cp <pdfbox jars> SplitPdf.java <입력.pdf> <출력폴더> <시작-끝:이름> ...
 */
public class SplitPdf {
    public static void main(String[] args) throws Exception {
        try (var doc = Loader.loadPDF(new File(args[0]))) {
            for (int i = 2; i < args.length; i++) {
                String[] spec = args[i].split(":", 2);
                String[] range = spec[0].split("-");
                int from = Integer.parseInt(range[0]), to = Integer.parseInt(range[1]);
                if (from < 1 || to > doc.getNumberOfPages() || from > to) throw new IllegalArgumentException("잘못된 범위: " + args[i]);
                File out = new File(args[1], spec[1] + ".pdf");
                try (var part = new PageExtractor(doc, from, to).extract()) {
                    part.save(out);
                }
                System.out.println(out.getName() + " (" + (to - from + 1) + "쪽)");
            }
        }
    }
}
