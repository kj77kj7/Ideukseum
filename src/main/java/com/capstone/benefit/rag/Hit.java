package com.capstone.benefit.rag;

/** 수업(10/07) Hit: 검색된 조각 본문 · 유사도 · 제도 id */
public record Hit(String text, double score, Object productId) {
}
