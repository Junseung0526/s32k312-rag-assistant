package com.example.springprojbackend.ingestion;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DirectoryIngestRunnerTest {

    @Test
    void indexesEveryFileAndContinuesAfterAFailure(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("a.md"), "A");
        Files.writeString(dir.resolve("b.md"), "B");
        Files.createDirectory(dir.resolve("sub")); // 폴더는 건너뛴다
        IndexingService service = mock(IndexingService.class);
        when(service.index(eq("a.md"), any())).thenThrow(new IOException("깨진 파일"));
        when(service.index(eq("b.md"), any())).thenReturn(new IndexingService.Result(1, false, 3));

        new DirectoryIngestRunner(service, dir).run(null);

        verify(service).index(eq("a.md"), any());
        verify(service).index(eq("b.md"), any()); // a.md 실패가 나머지 색인을 막지 않는다
        verifyNoMoreInteractions(service);
    }
}
