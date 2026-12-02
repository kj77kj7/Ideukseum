package com.capstone.benefit.rag;

import com.capstone.benefit.data.OfficialInfo;
import com.capstone.benefit.data.PublicDataService;
import com.capstone.benefit.model.Product;
import com.capstone.benefit.service.ProductCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.TextReader;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 제도 안내문 RAG. 수업(11/18) RagService의 ETL과 (10/07) 검색 방식을 그대로 따른다.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);

    @Autowired
    private VectorStore vectorStore;

    @Autowired
    private ProductCatalog catalog;

    @Autowired
    private PublicDataService publicDataService;

    @Value("${benefit.rag.chunk-size}")
    private int chunkSize;

    @Value("${benefit.rag.min-chunk-size-chars}")
    private int minChunkSizeChars;

    @Value("${benefit.rag.top-k}")
    private int topK;

    @Value("${benefit.rag.similarity-threshold}")
    private double similarityThreshold;

    @Value("${benefit.rag.load-on-startup:true}")
    private boolean loadOnStartup;

    private volatile boolean ready = false;
    private volatile int loadedChunks = 0;
    private volatile String statusMessage = "준비 중";

    /** 수업 RagService.etl: 올린 문서 파일을 추출-변환-적재한다 */
    public String etl(MultipartFile file, String productId) throws IOException {
        Resource resource = new ByteArrayResource(file.getBytes());
        int count = etl(resource, Map.of(
                "productId", productId == null || productId.isBlank() ? "upload" : productId,
                "title", String.valueOf(file.getOriginalFilename())));
        loadedChunks += count;
        ready = true;
        return "올린 문서를 추출-변환-적재 완료 (" + count + "조각)";
    }

    /**
     * 추출(Extract) → 변환(Transform) → 적재(Load)
     *
     * @param metadata 조각마다 붙일 메타데이터 (검색 필터와 출처 표시에 쓴다)
     */
    public int etl(Resource resource, Map<String, Object> metadata) {
        // Extract
        TextReader reader = new TextReader(resource);
        reader.getCustomMetadata().putAll(metadata);
        List<Document> documents = reader.read();
        // Transform: 한글은 토큰 경계에서 글자가 깨지지 않도록 문장부호를 찾는 최소 길이를 낮춘다
        List<Document> tDocuments = TokenTextSplitter.builder()
                .withChunkSize(chunkSize)
                .withMinChunkSizeChars(minChunkSizeChars)
                .build().apply(documents)
                .stream()
                // 조각만 봐도 어느 제도 이야기인지 알 수 있게 제목을 앞에 붙인다 (검색 · 답변 모두에 쓰인다)
                .map(d -> d.mutate().text("[" + metadata.get("title") + "]\n" + d.getText()).build())
                .toList();
        // Load
        vectorStore.add(tDocuments);
        return tDocuments.size();
    }

    /**
     * 서버가 켜지면 resources/docs의 제도 안내문과 공공 API 공식 안내문을 적재한다.
     * 수업에서는 /init 같은 요청으로 넣었지만, 메모리 저장소는 재시작하면 비므로 켜질 때 자동으로 넣는다.
     * 안내문이나 공식 안내가 바뀌면 바로 반영되도록 pgvector에 이미 있어도 기본 안내문은 지우고 새로 넣는다.
     * (사용자가 /rag/etl로 올린 문서는 그대로 둔다)
     */
    @Order(2)
    @EventListener(ApplicationReadyEvent.class)
    public void loadDocs() {
        if (!loadOnStartup) {
            statusMessage = "꺼져 있음 (benefit.rag.load-on-startup=false)";
            return;
        }
        long start = System.currentTimeMillis();
        try {
            List<String> ids = new ArrayList<>(catalog.findAll().stream().map(Product::id).toList());
            ids.add("guide");
            try {
                vectorStore.delete("productId in [" + ids.stream().map(id -> "'" + id + "'").collect(Collectors.joining(",")) + "]");
            } catch (UnsupportedOperationException e) {
                // 메모리 저장소는 켤 때 비어 있어 지울 것이 없다
            }

            int total = 0;
            for (Product p : catalog.findAll()) {
                Resource doc = new ClassPathResource("docs/" + p.id() + ".md");
                if (doc.exists()) {
                    total += etl(doc, Map.of("productId", p.id(), "title", p.name(), "kind", "guide"));
                }
            }
            total += etl(new ClassPathResource("docs/guide.md"), Map.of("productId", "guide", "title", "이득셈 계산 방법", "kind", "guide"));
            total += loadOfficialDocs();

            loadedChunks = total;
            ready = true;
            statusMessage = "안내문 적재 완료";
            log.info("[rag] 안내문 {}조각 적재 ({}ms)", total, System.currentTimeMillis() - start);
        } catch (Exception e) {
            statusMessage = "적재 실패: Ollama bge-m3 확인 필요";
            log.warn("[rag] 안내문 적재 실패, 검색 없이 동작합니다: {}", e.toString());
        }
    }

    /**
     * 공공 API 안내문 ETL: 받은 원문 글을 그대로 추출-변환-적재한다.
     * 지금 공식 안내는 kind=official, 바뀌기 전 제도의 안내는 kind=previous로 구분해 챗봇이 불확실하다고 밝히게 한다.
     */
    private int loadOfficialDocs() {
        int total = 0;
        for (OfficialInfo info : publicDataService.officialInfos()) {
            total += etl(new ByteArrayResource(info.toDocument().getBytes(StandardCharsets.UTF_8)),
                    Map.of("productId", info.productId(), "title", title(info), "kind", "official", "section", "공식 안내"));
        }
        for (OfficialInfo info : publicDataService.previousInfos()) {
            total += etl(new ByteArrayResource(info.toPreviousDocument().getBytes(StandardCharsets.UTF_8)),
                    Map.of("productId", info.productId(), "title", info.name(), "kind", "previous", "section", "변경 전 정보"));
        }
        log.info("[rag] 공식 안내 {}건 · 변경 전 정보 {}건 → {}조각 적재",
                publicDataService.officialInfos().size(), publicDataService.previousInfos().size(), total);
        return total;
    }

    private String title(OfficialInfo info) {
        return catalog.findById(info.productId()).map(Product::name).orElse(info.name());
    }

    /** 수업 searchDocument3: topK · 유사도 기준 · 메타데이터 필터 */
    public List<Document> search(String question, List<String> productIds) {
        if (!ready) {
            return List.of();
        }
        SearchRequest.Builder request = SearchRequest.builder()
                .query(question)
                .topK(topK)
                .similarityThreshold(similarityThreshold);
        if (!productIds.isEmpty()) {
            request.filterExpression("productId in [" + productIds.stream()
                    .map(id -> "'" + id + "'")
                    .collect(Collectors.joining(",")) + "]");
        }
        try {
            return vectorStore.similaritySearch(request.build());
        } catch (Exception e) {
            log.warn("[rag] 검색 실패 - 검색 없이 답변: {}", e.toString());
            return List.of();
        }
    }

    /** 한 제도의 안내문 조각 전부 (유사도 기준 없이 메타데이터 필터만) */
    public List<Document> findByProduct(String productId) {
        if (!ready) {
            return List.of();
        }
        try {
            return vectorStore.similaritySearch(SearchRequest.builder()
                    .query("신청 방법 필요 서류 유지 조건 중도해지")
                    .topK(10)
                    .similarityThresholdAll()
                    .filterExpression("productId == '" + productId + "'")
                    .build());
        } catch (Exception e) {
            log.warn("[rag] 제도 안내문 조회 실패: {}", e.toString());
            return List.of();
        }
    }

    public boolean isReady() {
        return ready;
    }

    public int loadedChunks() {
        return loadedChunks;
    }

    public String statusMessage() {
        return statusMessage;
    }
}
