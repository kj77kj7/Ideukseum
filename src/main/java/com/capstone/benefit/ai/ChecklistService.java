package com.capstone.benefit.ai;

import com.capstone.benefit.model.Product;
import com.capstone.benefit.rag.RagService;
import com.capstone.benefit.service.ProductCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.ListOutputConverter;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 수업(9/30) AiService2.listOutput2: ListOutputConverter로 목록을 받는다.
 * 제도 안내문(신청 방법 · 유지 조건)을 근거로 "신청 전에 준비할 것" 목록을 만든다.
 */
@Service
public class ChecklistService {

    private static final Logger log = LoggerFactory.getLogger(ChecklistService.class);

    private ChatClient chatClient;

    @Autowired
    private RagService ragService;

    @Autowired
    private ProductCatalog catalog;

    public ChecklistService(ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder.build();
    }

    public List<String> listOutput(String productId) {
        List<Document> docs = ragService.findByProduct(productId);
        if (docs.isEmpty()) {
            // 안내문을 아직 못 읽었으면 카탈로그의 조건을 그대로 보여 준다
            return catalog.findById(productId).map(Product::extraConditions).orElse(List.of());
        }
        // ListOutputConverter는 쉼표로 항목을 나누므로 "7,500만원"의 천 단위 쉼표를 미리 뺀다
        String guide = docs.stream().map(Document::getText).collect(Collectors.joining("\n"))
                .replaceAll("(\\d),(\\d{3})", "$1$2");
        List<String> items = chatClient.prompt()
                .user("""
                        다음 제도 안내문을 보고, 신청하기 전에 준비하거나 확인할 일을 5개 이내로 뽑아줘.
                        각 항목은 20자 안팎의 짧은 한국어 문장으로 쓰고, 안내문에 없는 내용은 넣지 마.
                        항목 안에는 쉼표를 쓰지 마. 숫자도 7500만원처럼 쉼표 없이 써.

                        안내문:
                        %s
                        """.formatted(guide))
                .call()
                .entity(new ListOutputConverter());
        log.info("[checklist] {} → {}", productId, items);
        return items;
    }
}
