package com.capstone.benefit.rag;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * memory 프로필: DB 없이 돌도록 메모리 벡터 저장소를 쓴다.
 * 그 밖에는 Spring AI 자동 설정이 PgVectorStore(benefit_vector_store 테이블)를 만든다.
 */
@Configuration
public class VectorStoreConfig {

    @Bean
    @Profile("memory")
    public VectorStore simpleVectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel).build();
    }
}
