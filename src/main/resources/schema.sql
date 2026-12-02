-- 수업 10/28 face_vector_store처럼 본문과 벡터를 함께 저장한다
CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE IF NOT EXISTS faq_vector_store (
    id        SERIAL PRIMARY KEY,
    content   TEXT,          -- 예시 질문
    intent    TEXT,          -- 질문 의도 (LIST, HOW, PRIVACY, GREETING, CONFLICT)
    embedding VECTOR(1024)   -- bge-m3 임베딩
);
