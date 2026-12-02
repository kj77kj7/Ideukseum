package com.capstone.benefit.faq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * 자주 묻는 질문 의미 매칭. 수업(10/28 · 11/04) FaceAuthService의 얼굴 검색을 질문 문장에 적용했다.
 * <ul>
 *     <li>얼굴 사진 → 벡터 : 질문 문장 → 벡터 (파이썬 서버 대신 Spring AI EmbeddingModel)</li>
 *     <li>signup : 예시 질문을 의도와 함께 등록. 이미 비슷한 질문이 있으면 등록하지 않는다</li>
 *     <li>login  : 가장 가까운 예시 질문을 찾고, 거리가 기준보다 멀면 "등록되지 않은 질문"</li>
 * </ul>
 */
@Service
@Profile("!memory")
public class FaqService {

    private static final Logger log = LoggerFactory.getLogger(FaqService.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EmbeddingModel embeddingModel;

    @Value("${benefit.faq.match-distance}")
    private double matchDistance;

    @Value("${benefit.faq.duplicate-distance}")
    private double duplicateDistance;

    /** 가장 가까운 예시 질문과 그 거리 */
    public record Match(String content, String intent, double distance) {
    }

    public String getVector(String text) {
        float[] vector = embeddingModel.embed(text);
        return Arrays.toString(vector).replace(" ", "");
    }

    /** 수업 signup: 비슷한 질문이 이미 있으면 등록하지 않는다 */
    public String add(String question, String intent) {
        String strVec = getVector(question);
        var list = jdbcTemplate.queryForList(
                "SELECT (embedding <=> ?::vector) AS distance FROM faq_vector_store ORDER BY embedding <=> ?::vector LIMIT 1",
                strVec, strVec);
        if (!list.isEmpty() && (Double) list.get(0).get("distance") < duplicateDistance) {
            return "이미 등록된 질문입니다.";
        }
        jdbcTemplate.update("""
                INSERT INTO faq_vector_store (content, intent, embedding) VALUES (?, ?, ?::vector)
                """, question, intent, strVec);
        return question + " → " + intent + " 등록되었습니다.";
    }

    /** 수업 login: 가장 가까운 예시 질문. 아무것도 없으면 null */
    public Match nearest(String question) {
        String strVec = getVector(question);
        String sql = "SELECT content, intent, (embedding<=>?::vector) AS distance FROM faq_vector_store ORDER BY embedding <=> ?::vector LIMIT 1";
        var list = jdbcTemplate.queryForList(sql, strVec, strVec);
        if (list.isEmpty()) {
            return null;
        }
        Map<String, Object> row = list.get(0);
        return new Match((String) row.get("content"), (String) row.get("intent"), (Double) row.get("distance"));
    }

    /** 거리가 기준 안이면 그 질문의 의도, 아니면 null (수업: "등록된 사용자가 아닙니다") */
    public String findIntent(String question) {
        try {
            Match m = nearest(question);
            if (m == null || m.distance() > matchDistance) {
                return null;
            }
            log.info("[faq] '{}' ≈ '{}' ({}, 거리 {})", question, m.content(), m.intent(), Math.round(m.distance() * 1000) / 1000.0);
            return m.intent();
        } catch (Exception e) {
            log.warn("[faq] 매칭 실패, 건너뜀: {}", e.toString());
            return null;
        }
    }

    /** 처음 켤 때 예시 질문을 등록한다 */
    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        try {
            Integer count = jdbcTemplate.queryForObject("SELECT count(*) FROM faq_vector_store", Integer.class);
            if (count != null && count > 0) {
                log.info("[faq] 예시 질문 {}개 사용", count);
                return;
            }
            SEED.forEach((intent, questions) -> questions.forEach(q -> add(q, intent)));
            log.info("[faq] 예시 질문 등록 완료");
        } catch (Exception e) {
            log.warn("[faq] 예시 질문 등록 실패: {}", e.toString());
        }
    }

    private static final Map<String, List<String>> SEED = Map.of(
            "LIST", List.of(
                    "어떤 제도들을 비교해 주나요?",
                    "무슨 혜택들이 있어요?",
                    "받을 수 있는 지원금 종류 알려줘",
                    "다루는 상품 목록 보여줘"),
            "HOW", List.of(
                    "이거 어떻게 사용하는 거예요?",
                    "뭘 입력해야 계산해 줘요?",
                    "어떤 정보를 넣어야 돼요?",
                    "계산하려면 어떤 정보가 필요해요?"),
            "PRIVACY", List.of(
                    "제 개인정보 저장돼요?",
                    "입력한 정보는 어디에 쓰여요?",
                    "주민번호 입력해야 하나요?",
                    "계좌 연동이나 본인인증 해야 해요?"),
            "GREETING", List.of(
                    "안녕하세요",
                    "하이",
                    "반가워요",
                    "처음 써 봐요"),
            "CONFLICT", List.of(
                    "같이 가입하면 안 되는 제도가 있어요?",
                    "중복으로 못 받는 혜택 있어요?",
                    "동시에 들 수 없는 상품 알려줘"));
}
