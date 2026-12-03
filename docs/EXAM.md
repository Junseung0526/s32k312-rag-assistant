# 시험 당일 (12/17) 체크리스트

## 1. 실행 (5분)

```bash
cd 2026-spring-boot-term-project-junseung0526
docker compose up -d                      # 앱 + DB (색인 데이터는 볼륨에 그대로 있음)
curl -s -G localhost:8080/api/v1/query --data-urlencode 'query=S32K312의 ADC 해상도는?'
cloudflared tunnel --url http://localhost:8080   # 나온 https://….trycloudflare.com 주소 제출
```

- Tailscale은 끈다 (켜 두면 이 맥에서 trycloudflare 주소가 바로 안 열릴 수 있음).
- `docker compose down -v`, `docker volume prune` 금지 (색인 다시 하면 7시간).

## 2. 엔드포인트 추가 (30분)

참고할 예시는 `web/ExtraController.java`(문서 목록·삭제·질의 기록)와 `ExtraControllerTest.java`에 있다.

1. 명세의 경로·메서드·응답 JSON을 그대로 옮긴다 (키 이름, 상태 코드, 메시지 문구).
2. 컨트롤러 메서드 추가. DB가 필요하면 `JdbcClient`로 SQL 한 줄, JWT가 필요하면 `auth.authorized(token)`.
3. 오류 응답은 `DocumentController.error(HttpStatus.X, "메시지")` (`{"status":"error","message":…}`).
4. 테스트 한 개: `ExtraControllerTest`를 복사해 경로만 바꾼다.
5. 확인과 반영:

```bash
./gradlew test --tests '*ExtraControllerTest'
docker compose up -d --build app          # 실패하면: DOCKER_BUILDKIT=0 docker build -t 2026-spring-boot-term-project-junseung0526-app . && docker compose up -d --no-build app
curl -s localhost:8080/api/v1/<새 경로>
git add <파일> && git commit -m "feat(web): <설명>" && git push
```

## 3. 표 (DB)

| 테이블 | 컬럼 |
|---|---|
| `document` | id, name, content_hash, index_version, size, created_at |
| `document_chunk` | id, document_id, content, section, page, embedding, content_tsv |
| `conversation` | id, title, created_at |
| `message` | id, conversation_id, role(`user`/`assistant`), content, created_at |
| `message_source` | message_id, chunk_id, document_name, section, page, similarity |
