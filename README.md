# 기말 프로젝트

- RAG를 사용한 채팅 시스템
    - S32K312EVB 관련 정보를 알려주는 채팅 시스템을 개발한다
- Spring Boot + PostgreSQL + Rest API + Gemma4 LLM + Qwen Embedding

![image.png](image.png)

- Spring Boot + PostgreSQL + Rest API
    - Spring Boot와 PostgreSQL은 모두 docker를 사용할 것
- Gemma4 LLM: 학과 H100 서버
    - base-url: http://llm.ycbjkim.com
    - endpoint: /v1/chat/completions  (OpenAI API와 동일)
    - api-key: 추후 공개
    - model: yc-gemma-4-26b-a4b
- Qwen Embedding: 학과 우분투 서버
    - POST http://aisw.kbasin.com/v1/embeddings
        - request body - JSON

            ```json
            {
            	"input": [
            		"ADC는 최대 몇 비트의 해상도를 지원합니까?"
            	],
            	"type": "query"
            }
            ```

            ```json
            {
            	"input": [
            		"ADC는 최대 12 비트의 해상도를 지원합니다.",
            		"DMA를 위한 채널은 4개가 있습니다."
            	],
            	"type": "document"
            }
            ```

        - response body - JSON

            ```json
            {
              "model": "Qwen3-Embedding-0.6B",
              "dimension": 1024,
              "data": [
                {
                  "index": 0,
                  "embedding": [
                    0.0123,
                    -0.0345,
                    ...
                  ]
                }
              ]
            }
            ```


#### 구현해야 할 서비스 API 목록
- [목록 명세 보기 (링크)](./docs/API.md)

#### 주의사항

- 최대 2명까지 팀으로 가능. 하지만 1명일 경우에 비하여 각자 받는 점수는 20% 삭감
- 각 팀은 두 가지 테스트를 수행해야 함.
  - 단위 테스트: JUnit 테스트
  - 통합 테스트: E2E 테스트 시나리오 (Postman 사용)
- 자동배포(CI/CD)를 구현해야 함.
  - 팀 별로 배포용 서버 제공
  - Cloudflare를 통해 도메인 이름 할당 예정

#### 제출물
- 1차 제출 
  - 제안서
    - 사용할 기술스택 및 소프트웨어 구성도를 포함할 것
    - docs 폴더 및에 PROPOSAL.md 이름으로 만들 것
- 2차 제출
    - 소스코드: Spring Boot 코드 (JUnit 테스트 포함)
        - 배정된 GitHub repository에 올릴 것
    - 테스트 케이스: Postman 테스트 컬렉션 파일(Json 포맷)
        - 배정된 GitHub repository에 올릴 것
        - 테스트 순서에 맞게 파일 이름을 붙일 것 (1.json, 2.json)

#### 채점 기준
- 단위 테스트의 테스트 커버리지 확인
- 통합 테스트 통과 개수
    - 모든 팀이 제출한 테스트 시나리오를 모아서 테스트할 예정임