# S32K312EVB RAG 채팅 시스템 제안서

> 작성자: 김준승 (22260018) · 개인 프로젝트

## 1. 프로젝트 개요

S32K312EVB·S32K312 MCU 질문에 답하는 RAG 채팅 시스템이다. 기술 문서(데이터시트, 레퍼런스 매뉴얼, EVB 가이드)를 벡터·키워드로 검색해 LLM이 **근거와 출처를 붙여** 답한다. 목표는 LLM이 모르는 보드 고유 정보(핀 배치, 주변장치, 클럭)까지 정확히 답하는 것이다.

## 2. 기술 스택

| 구분 | 기술 |
|---|---|
| 언어 / 프레임워크 | Java 25, Spring Boot 4.1.1, Gradle 9.8.x |
| LLM / 임베딩 | Gemma4 `yc-gemma-4-26b-a4b` (`RestClient`, OpenAI 호환) / Qwen3-Embedding-0.6B (`RestClient`, 1024차원) |
| DB | PostgreSQL 18 + pgvector 0.8 (`pgvector/pgvector:pg18`), JPA + JdbcClient(벡터·키워드 검색 SQL), Flyway |
| 문서 파싱 | Apache PDFBox 3.0.8 (PDF), Apache POI 5.4.1 (xlsx), zip·md·txt·C 소스 |
| 테스트 | JUnit 5, Mockito, MockMvc, JaCoCo, Postman/Newman |
| 배포 | Docker Compose, GitHub Actions (self-hosted Windows 러너), Cloudflare(학과 배정 도메인) |

- **Java 25**: 외부 API 대기가 대부분인 구조라 가상 스레드를 쓴다. Java 24에서 pinning 문제가 해결됐기 때문에 Java 25를 고른다.
- **LLM 호출**: Spring AI는 쓰지 않고 `RestClient`로 직접 호출한다. 재시도·타임아웃을 직접 제어하고, 테스트를 쉽게 하려고 `LlmClient` 인터페이스로 감싼다.
- **임베딩·벡터 검색은 직접 구현**: Qwen 서버의 `type`(`query`/`document`) 구분과 검색 조건을 직접 제어하기 위해서다.

## 3. 시스템 구성도

```mermaid
flowchart LR
    U[사용자 / Postman] -->|HTTPS| CF[Cloudflare<br/>학과 배정 도메인]
    CF -->|:8080| APP

    subgraph SERVER[배포 서버 - Docker Compose]
        APP[Spring Boot 애플리케이션]
        DB[(PostgreSQL + pgvector)]
        APP <-->|JDBC| DB
    end

    APP -->|임베딩| EMB[Qwen3-Embedding<br/>학과 서버]
    APP -->|채팅| LITELLM[LiteLLM 프록시]
    LITELLM --> LLM[Gemma4 26B<br/>학과 H100]

    GA[GitHub Actions] -->|이미지 artifact| RUNNER[self-hosted 러너<br/>배포 서버]
    RUNNER -->|docker compose up| SERVER
```

## 4. RAG 구현 방식

### 4.1 색인

```mermaid
flowchart LR
    A[PDF 문서] --> B[텍스트 추출] --> C[정제] --> D[청킹] --> E[임베딩 + tsvector] --> F[(PostgreSQL<br/>벡터 + 키워드 색인)]
```

- **정제**: 머리글·바닥글을 제거하고 페이지 번호는 출처용으로 보존한다. 핀 배치 표(IOMUX 엑셀)는 행마다 `열 이름: 값` 형태로 바꿔 색인한다. PDF 텍스트의 NUL 문자는 제거한다.
- **청킹**: 장·절 기준으로 나누고 500~800자 초과 시 재분할한다(overlap 100자). 섹션 제목을 앞에 붙여 임베딩한다.
- **키워드 색인**: 키워드 검색용으로 섹션 제목+본문을 `tsvector`(`simple` 설정)로 만들어 함께 저장한다.
- **재색인**: 파일 해시와 색인 설정 버전이 같으면 건너뛰고, 다르면 청크를 교체한다. 임베딩을 먼저 끝낸 뒤 교체만 한 트랜잭션으로 처리해, 실패해도 기존 데이터가 유지된다.
- 원본 PDF는 저작권 때문에 저장소에 올리지 않고 서버에서만 색인한다.

### 4.2 질의

```mermaid
sequenceDiagram
    participant U as 사용자
    participant A as Spring Boot
    participant E as Qwen 임베딩
    participant D as PostgreSQL
    participant L as Gemma4

    U->>A: 질문
    A->>E: 질문 임베딩 (type: query)
    A->>D: 벡터 검색 + 키워드 검색 → RRF로 합쳐 top-5
    A->>L: 프롬프트 + 검색 결과
    L-->>A: 답변
    A->>D: 질문·답변·출처 저장
    A-->>U: 답변 (출처는 답변 본문에 포함)
```

- **하이브리드 검색**: 벡터 검색은 의미가 비슷한 문장은 잘 찾지만, `PTA0`, `0x4000_0000`처럼 핀 이름·레지스터 주소를 묻는 질문에는 약하다. 그래서 벡터 검색(코사인 유사도)과 키워드 검색(PostgreSQL 전문 검색, `ts_rank`)을 각각 상위 20개씩 돌린다. 두 결과는 순위 기반 RRF(Reciprocal Rank Fusion)로 합쳐 상위 5개를 쓴다(같은 내용 청크는 하나만, 한 문서는 최대 2개). 별도 검색 서버 없이 PostgreSQL 하나로 처리된다.
- **영문 재작성**: 문서·예제 코드는 대부분 영문이라, 한국어 질문은 LLM으로 영문 검색어를 만들어 벡터·키워드 검색을 한 번 더 하고 함께 RRF로 합친다. 근거 여부 판단은 원래 질문으로만 한다(`docs/EVAL.md`).
- **프롬프트**: "참고 문서에 근거해 한국어로 답하고, 없으면 모른다고 답하라"는 지시와 참고 문서(출처 포함)로 구성한다. 질문마다 독립적으로 처리하며(후속 질문·대화 이력은 사용하지 않는다), 질문·답변·출처는 DB에 기록한다.
- **환각 방지**: 벡터 유사도 임계값을 넘는 결과도, 키워드가 일치하는 결과도 없으면 LLM을 호출하지 않고 "관련 정보를 찾지 못했습니다"를 반환한다.

### 4.3 검색 품질 평가

질문 20~30개와 정답 페이지로 평가셋을 만들고, **Recall@k, MRR, 무관 질문 차단율**로 청크 크기·top-k·임계값을 정한다. 평가셋에는 핀 이름·레지스터 주소를 묻는 질문을 포함하고, **벡터 단독과 하이브리드를 같은 기준으로 비교**한다.

## 5. 데이터베이스

| 테이블 | 주요 컬럼 |
|---|---|
| `document` | name(유니크), content_hash, index_version |
| `document_chunk` | document_id, content, section, page, embedding(vector 1024, HNSW 인덱스), content_tsv(tsvector, GIN 인덱스) |
| `conversation` | title |
| `message` | conversation_id, role, content |
| `message_source` | message_id, chunk_id(삭제 시 NULL), 문서명·섹션·페이지 복사본, similarity |

`message_source`에 출처 정보를 복사해 두므로, 재색인 후에도 과거 답변의 출처가 남는다.

## 6. API 및 외부 연동

- **API**: 과제 명세(`docs/API.md`)의 경로·필드·상태 코드를 **그대로** 따른다. 모든 팀의 Postman 시나리오로 통합 테스트하기 때문이다.
- **LLM 서버**: LiteLLM 프록시라 OpenAI 형식으로 호출한다. 사용량 제한이 있어 JUnit에서는 Mock을 쓴다.
- **오류 처리**:

| 상황 | 처리 |
|---|---|
| 429 한도 초과, 502/503 | 짧은 백오프로 최대 2회 재시도 |
| 401 / 403 | 재시도 없이 즉시 오류 |
| 타임아웃 (LLM 50초, 임베딩 10초) | 재시도 없이 즉시 오류 |

- **시간 예산**: Cloudflare는 응답을 약 100초까지만 기다리고 넘으면 `524`를 반환한다. 그래서 문서 업로드는 색인을 비동기로 처리해 바로 응답하고, 질의는 타임아웃(임베딩 10초, LLM 50초)과 재시도 최대 2회로 상한을 둔다. 최악의 경우(재시도 전부 소진)에는 100초를 넘을 수 있어 별도 전체 시한은 아직 없다.
- 재시도는 직접 구현한 위 표의 정책만 적용한다.
- API 키는 환경 변수로 주입하고 응답·로그에 남기지 않는다.

## 7. 테스트 전략

- **단위 테스트**: 청킹, 프롬프트, RAG 흐름(결과 없으면 LLM 미호출 등), 재색인, 외부 클라이언트 오류 처리, Controller, 벡터·키워드 검색과 RRF 결합. 라인 커버리지 **80% 이상**을 목표로 하며 현재 84%다. DB가 필요한 테스트는 로컬·CI의 pgvector 컨테이너(`rag_test`)를 쓴다.
- **E2E (Postman)**: 시나리오별 컬렉션 `01.json`, `02.json` …을 테스트 저장소의 `collections/`에 둔다. LLM 답변은 매번 달라서 구조와 핵심 키워드만 검증한다. 타임아웃은 서버·Cloudflare보다 긴 110초로 둔다.

## 8. 형상 관리 (Git)

- **GitHub Flow**: `main`은 항상 배포 가능 상태로 두고 PR로만 반영한다(CI 통과 필수). 작업 브랜치는 `feat/…`, `fix/…` 형식으로 쓰고 Squash merge한다.
- **커밋**: Conventional Commits 형식이다. 예: `feat(ingestion): PDF 텍스트 추출 구현`
- **보안**: `.env`와 원본 PDF는 `.gitignore`로 제외하고, Push protection을 켠다.
- **릴리스·롤백**: 마일스톤마다 `v0.x.0` 태그를 단다. 문제가 생기면 이전 이미지 태그로 롤백한다.

```mermaid
%%{init: {'theme': 'base', 'gitGraph': {'rotateCommitLabel': false, 'mainBranchOrder': 9}, 'themeVariables': {
  'fontSize': '14px',
  'git0': '#4B6A88', 'gitBranchLabel0': '#FFFFFF',
  'git1': '#4B6A88', 'gitBranchLabel1': '#FFFFFF',
  'git2': '#9B5C5C', 'gitBranchLabel2': '#FFFFFF',
  'git3': '#334155', 'gitBranchLabel3': '#FFFFFF',
  'commitLabelColor': '#1F2937', 'commitLabelBackground': '#FFFFFF', 'commitLabelFontSize': '13px',
  'tagLabelColor': '#1F2937', 'tagLabelBackground': '#E5E7EB', 'tagLabelBorder': '#6B7280', 'tagLabelFontSize': '13px'
}}}%%
gitGraph
    commit id: "초기 설정"
    branch feat/ingestion
    checkout feat/ingestion
    commit id: "PDF 추출"
    commit id: "청킹"
    checkout main
    merge feat/ingestion id: "색인 완료" tag: "v0.1.0"
    branch feat/chat-api
    checkout feat/chat-api
    commit id: "벡터 검색"
    checkout main
    branch fix/retry
    checkout fix/retry
    commit id: "429 재시도"
    checkout main
    merge fix/retry id: "수정 반영"
    checkout feat/chat-api
    commit id: "LLM 연동"
    checkout main
    merge feat/chat-api id: "채팅 API" tag: "v0.2.0"
```

> 진회색 `main` · 청회색 기능 브랜치(`feat/…`) · 적갈색 버그 수정(`fix/…`) · 회색 상자 버전 태그

## 9. CI/CD

```mermaid
flowchart LR
    A[main push] --> B[빌드 + 테스트] --> C[Docker 이미지] --> D[이미지 artifact] --> E[서버 self-hosted 러너가 compose로 교체] --> F[헬스 체크]
```

테스트에 실패하면 배포하지 않는다. 서버에서는 앱과 DB를 Docker Compose로 함께 띄운다. 비밀값은 GitHub `production` environment 시크릿으로 넘긴다.

- **외부 공개**: 학과가 배정한 Cloudflare 도메인이 서버의 8080 포트로 연결된다. HTTPS는 Cloudflare가 처리한다.

## 10. 개발 일정

| 주차 | 주요 작업 | 완료 기준 |
|---|---|---|
| 1 | 저장소·CI·Docker Compose 구성, LLM·임베딩 서버 연결 확인 | CI 통과, 앱·DB 실행 |
| 2 | 문서 수집, 추출·청킹·색인, 재색인 | 문서 전체 색인 (`v0.1.0`) |
| 3 | 하이브리드 검색, LLM 연동, 채팅 API | 출처 포함 답변 (`v0.2.0`) |
| 4 | API 명세 전체 구현, 예외 처리, 단위 테스트 | 커버리지 80% |
| 5 | Postman E2E, 배포·Cloudflare 도메인 연결, 검색 품질 튜닝 | 배포 후 E2E 통과 (`v1.0.0`) |
