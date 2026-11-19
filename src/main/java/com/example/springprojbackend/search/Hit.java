package com.example.springprojbackend.search;

/** similarity는 벡터 검색에 걸린 경우만 값이 있다(코사인 유사도). */
public record Hit(long chunkId, String documentName, String section, Integer page, String content, Double similarity) {}
