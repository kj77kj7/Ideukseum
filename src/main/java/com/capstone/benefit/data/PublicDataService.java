package com.capstone.benefit.data;

import com.capstone.benefit.service.ProductCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 서버가 켜질 때 공공 API에서 제도 공식 안내와 적금 금리를 받아 둔다.
 * <p>
 * - 금융상품한눈에: 은행 12개월 적금 기본금리 평균 → 화면에 보여 주는 참고 금리 (계산에는 쓰지 않음)
 * - 보조금24 · 복지로 · 온통청년: 제도 공식 안내 원문 → 화면 링크 · RAG 근거 문서
 * - 온통청년: 바뀌기 전 제도(청년도약계좌) 안내 → '변경 전 정보' RAG 문서
 * <p>
 * 한 API가 실패해도 나머지는 그대로 쓴다.
 */
@Service
public class PublicDataService {

    private static final Logger log = LoggerFactory.getLogger(PublicDataService.class);

    public record SourceStatus(String name, String org, String kind, String cycle, String status, String detail) {
    }

    @Autowired
    private PublicDataClient client;

    @Autowired
    private ProductCatalog catalog;

    @Value("${benefit.api.load-on-startup:true}")
    private boolean loadOnStartup;

    private final Map<String, OfficialInfo> official = new LinkedHashMap<>();
    private volatile List<OfficialInfo> previous = List.of();
    private volatile List<SourceStatus> statuses = List.of();
    private volatile String lastSync = "-";

    /** RagService.loadDocs보다 먼저 실행되어야 공식 안내문까지 함께 적재된다 */
    @Order(1)
    @EventListener(ApplicationReadyEvent.class)
    public void sync() {
        if (!loadOnStartup) {
            statuses = List.of(new SourceStatus("공공 데이터 API", "-", "Open API", "-", "off", "꺼져 있음"));
            return;
        }
        long start = System.currentTimeMillis();
        List<SourceStatus> result = new ArrayList<>();

        // 1. 금융상품한눈에 → 일반 적금 평균 금리 (참고용)
        try {
            List<Double> rates = client.savingRates12Months();
            double avg = rates.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
            double rate = Math.round(avg * 100) / 100.0;
            catalog.updateMarketRate(rate);
            result.add(ok("금융상품 통합비교공시", "금융감독원", "12개월 적금 %d개 기본금리 평균 연 %.2f%% (참고용)".formatted(rates.size(), rate)));
        } catch (Exception e) {
            result.add(fail("금융상품 통합비교공시", "금융감독원", e));
        }

        // 2. 보조금24: 현금 지원 제도
        result.add(collect("공공서비스(혜택) 정보", "행정안전부", List.of(
                () -> client.gov24Service("youth-rent", "161300000099"),
                () -> client.gov24Service("job-seeking", "149200005007"),
                () -> client.gov24Service("eitc", "105100000001"))));

        // 3. 복지로: 자산형성 지원 사업
        result.add(collect("중앙부처 복지서비스", "한국사회보장정보원", List.of(
                () -> client.welfareService("youth-tomorrow", "WLF00000060"),
                () -> client.welfareService("hope-savings", "WLF00000100"))));

        // 4. 온통청년: 정책금융상품
        result.add(collect("청년정책 통합정보", "온통청년", List.of(
                () -> client.youthPolicy("youth-future", "청년미래적금", "금융위원회"),
                () -> client.youthPolicy("housing-dream", "청년주택드림청약통장", "국토교통부"))));

        // 5. 온통청년: 변경 전 정보 (청년미래적금으로 재편되기 전의 청년도약계좌)
        try {
            previous = withRetry(() -> client.youthPolicy("youth-future", "청년도약계좌", "금융위원회")).stream().toList();
        } catch (Exception e) {
            log.warn("[api] 변경 전 정보 호출 실패: {}", e.toString());
        }

        // API로 받지 않는 데이터
        result.add(new SourceStatus("제도 계산 수치 (지원금 · 한도 · 소득 기준)", "공식 안내문 기준 직접 정리", "정규화", "제도 개편 시", "manual",
                "API 원문 문장에서 공식 수치만 옮겨 적음"));
        result.add(new SourceStatus("2026년 기준중위소득", "보건복지부 고시", "고시", "매년", "manual",
                "1인 가구 월 2,564,238원"));

        statuses = List.copyOf(result);
        lastSync = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm"));
        log.info("[api] 공공 데이터 수집 완료: 공식 안내 {}건, 변경 전 정보 {}건, 참고 금리 연 {}% ({}ms)",
                official.size(), previous.size(), catalog.marketRate(), System.currentTimeMillis() - start);
    }

    /** API 호출 하나. 예외를 던질 수 있어 Supplier 대신 따로 둔다 */
    private interface Call {
        Optional<OfficialInfo> get() throws Exception;
    }

    private SourceStatus collect(String name, String org, List<Call> calls) {
        int okCount = 0;
        String error = null;
        for (Call call : calls) {
            try {
                Optional<OfficialInfo> info = withRetry(call);
                if (info.isPresent()) {
                    synchronized (official) {
                        official.put(info.get().productId(), info.get());
                    }
                    okCount++;
                }
            } catch (Exception e) {
                error = e.getMessage();
                log.warn("[api] {} 호출 실패: {}", name, e.toString());
            }
        }
        if (okCount == 0) {
            return new SourceStatus(name, org, "Open API", "서버 시작 시", "fail", error == null ? "결과 없음" : error);
        }
        String detail = "제도 %d/%d건 공식 안내 수집".formatted(okCount, calls.size());
        return okCount == calls.size() ? ok(name, org, detail)
                : new SourceStatus(name, org, "Open API", "서버 시작 시", "fail", detail + " · " + error);
    }

    /** 공공 API가 가끔 응답이 늦어 한 번 더 시도한다 */
    private static Optional<OfficialInfo> withRetry(Call call) throws Exception {
        try {
            return call.get();
        } catch (Exception first) {
            log.info("[api] 재시도: {}", first.toString());
            return call.get();
        }
    }

    private static SourceStatus ok(String name, String org, String detail) {
        return new SourceStatus(name, org, "Open API", "서버 시작 시", "ok", detail);
    }

    private static SourceStatus fail(String name, String org, Exception e) {
        log.warn("[api] {} 호출 실패: {}", name, e.toString());
        return new SourceStatus(name, org, "Open API", "서버 시작 시", "fail", String.valueOf(e.getMessage()));
    }

    public List<OfficialInfo> officialInfos() {
        synchronized (official) {
            return List.copyOf(official.values());
        }
    }

    public List<OfficialInfo> previousInfos() {
        return previous;
    }

    public Optional<OfficialInfo> officialInfo(String productId) {
        synchronized (official) {
            return Optional.ofNullable(official.get(productId));
        }
    }

    public List<SourceStatus> statuses() {
        return statuses;
    }

    public String lastSync() {
        return lastSync;
    }
}
