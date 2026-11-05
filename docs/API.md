# 서비스 API 목록

- POST /api/v1/document
    - 임베딩할 파일을 업로드하기 위한 API
        - pdf 파일, md 파일, txt 파일, C 코드 관련 파일, zip 파일(코드 압축시)
    - Header
        - “Authorization”: jwt
        - 로그인 없이 미리 jwt를 고정하여 사용하는 것으로 한다.
    - Request body - multipart/form-data
        - Key: file, Value: file Blob
    - Response body - JSON
        - 200

            ```json
            {
              "status": "success",
              "id": "xxxx",
              "filename": "abc.pdf",
              "size": 2345690,
              "createdAt": "2026-10-16T12:34:56Z"
            }
            ```

        - 400

            ```json
            {
              "status": "error",
              "message": "파일을 첨부해주세요."
            }
            ```

        - 401

            ```json
            {
              "status": "error",
              "message": "토큰에 오류가 있습니다."
            }
            ```

        - 413

            ```json
            {
              "status": "error"
              "message": "최대 업로드 크기는 1MB입니다."
            }
            ```

- GET /api/v1/query
    - 사용자의 질문을 처리하기 위한 API
    - Request body - JSON

        ```json
        {
          "query": "S32K312EVB 보드에서 RED색 LED를 토글하는 코드를 MCAL 방식으로 작성해주세요."
        }
        ```

    - Response body - JSON
        - 200

            ```json
            {
              "status": "success",
              "content": "xxxxdflka;lfdksl;afjsklajdflsdfkjal;fkasl;fj"
            }
            ```

        - 200

            ```json
            {
              "status": "fail",
              "content": "내부에서 처리하지 못했습니다."
            }
            ```
