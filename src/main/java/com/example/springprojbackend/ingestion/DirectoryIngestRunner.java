package com.example.springprojbackend.ingestion;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** 서버에서 원본 문서를 색인한다 (업로드 API의 1MB 제한과 무관). app.ingest-dir 지정 시에만 동작. */
@Component
@ConditionalOnProperty("app.ingest-dir")
public class DirectoryIngestRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DirectoryIngestRunner.class);

    private final IndexingService service;
    private final Path dir;

    public DirectoryIngestRunner(IndexingService service, @org.springframework.beans.factory.annotation.Value("${app.ingest-dir}") Path dir) {
        this.service = service;
        this.dir = dir;
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(Files::isRegularFile).sorted().toList()) {
                try {
                    var r = service.index(f.getFileName().toString(), Files.readAllBytes(f));
                    log.info("ingest {} -> skipped={} chunks={}", f.getFileName(), r.skipped(), r.chunks());
                } catch (Exception e) {
                    log.warn("ingest {} 실패: {}", f.getFileName(), e.toString());
                }
            }
        }
    }
}
