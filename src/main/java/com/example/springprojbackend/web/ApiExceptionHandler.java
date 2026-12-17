package com.example.springprojbackend.web;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, Object>> tooLarge() {
        return DocumentController.error(HttpStatus.PAYLOAD_TOO_LARGE, "최대 업로드 크기는 1MB입니다.");
    }

    // /document/abc, ?limit=abc 처럼 숫자 자리에 문자가 오면 Spring 기본 형식 대신 명세 형식으로
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<Map<String, Object>> badParam(MethodArgumentTypeMismatchException e) {
        return DocumentController.error(HttpStatus.BAD_REQUEST, "잘못된 요청 값입니다: " + e.getName());
    }

    // 질의 body가 깨진 JSON이어도 명세대로 200 + fail
    @ExceptionHandler(HttpMessageNotReadableException.class)
    Map<String, String> unreadable() {
        return Map.of("status", "fail", "content", "내부에서 처리하지 못했습니다.");
    }
}
