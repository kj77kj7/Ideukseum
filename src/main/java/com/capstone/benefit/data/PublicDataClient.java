package com.capstone.benefit.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.StreamSupport;

/**
 * 공공 Open API 호출. 수업(10/28) FaceService처럼 WebClient로 부르고 block()으로 결과를 받는다.
 */
@Component
public class PublicDataClient {

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${benefit.api.data-go-kr-key:}")
    private String dataGoKrKey;

    @Value("${benefit.api.youth-center-key:}")
    private String youthCenterKey;

    @Value("${benefit.api.finlife-key:}")
    private String finlifeKey;

    @Value("${benefit.api.timeout-seconds:15}")
    private int timeoutSeconds;

    private final WebClient webClient;

    public PublicDataClient(WebClient.Builder webClientBuilder) {
        // 금융상품한눈에 응답이 커서(약 70KB) 버퍼를 넉넉히 둔다
        this.webClient = webClientBuilder
                .codecs(c -> c.defaultCodecs().maxInMemorySize(4 * 1024 * 1024))
                .build();
    }

    /* ---------- 금융감독원 금융상품한눈에: 적금 금리 ---------- */

    /** 은행 적금 상품의 12개월 기본금리 목록 (연 %) */
    public List<Double> savingRates12Months() {
        String body = webClient.get()
                .uri(u -> u.scheme("https").host("finlife.fss.or.kr")
                        .path("/finlifeapi/savingProductsSearch.json")
                        .queryParam("auth", finlifeKey)
                        .queryParam("topFinGrpNo", "020000")   // 은행
                        .queryParam("pageNo", 1)
                        .build())
                .retrieve()
                .bodyToMono(String.class)
                .block(timeout());
        JsonNode result = read(body).path("result");
        if (!"000".equals(result.path("err_cd").asText())) {
            throw new IllegalStateException("금융상품한눈에 오류: " + result.path("err_msg").asText());
        }
        List<Double> rates = new ArrayList<>();
        for (JsonNode option : result.path("optionList")) {
            if ("12".equals(option.path("save_trm").asText()) && option.hasNonNull("intr_rate")) {
                rates.add(option.path("intr_rate").asDouble());
            }
        }
        return rates;
    }

    /* ---------- 행정안전부 공공서비스(혜택) 정보 (보조금24) ---------- */

    public Optional<OfficialInfo> gov24Service(String productId, String serviceId) {
        String body = webClient.get()
                .uri(u -> u.scheme("https").host("api.odcloud.kr")
                        .path("/api/gov24/v3/serviceList")
                        .queryParam("page", 1)
                        .queryParam("perPage", 1)
                        .queryParam("serviceKey", dataGoKrKey)
                        .queryParam("cond[서비스ID::EQ]", serviceId)
                        .build())
                .retrieve()
                .bodyToMono(String.class)
                .block(timeout());
        JsonNode data = read(body).path("data");
        if (data.isEmpty()) {
            return Optional.empty();
        }
        JsonNode s = data.get(0);
        return Optional.of(new OfficialInfo(productId, "행정안전부 공공서비스(혜택) 정보",
                s.path("서비스ID").asText(),
                s.path("서비스명").asText(),
                s.path("소관기관명").asText(),
                s.path("서비스목적요약").asText(),
                s.path("선정기준").asText(),
                s.path("지원내용").asText(),
                s.path("신청기한").asText(),
                s.path("상세조회URL").asText(),
                dotDate(s.path("수정일시").asText())));
    }

    /* ---------- 한국사회보장정보원 중앙부처 복지서비스 (복지로) ---------- */

    public Optional<OfficialInfo> welfareService(String productId, String servId) throws Exception {
        String body = webClient.get()
                .uri(u -> u.scheme("https").host("apis.data.go.kr")
                        .path("/B554287/NationalWelfareInformationsV001/NationalWelfaredetailedV001")
                        .queryParam("serviceKey", dataGoKrKey)
                        .queryParam("callTp", "D")
                        .queryParam("servId", servId)
                        .build())
                .retrieve()
                .bodyToMono(String.class)
                .block(timeout());
        Element root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)))
                .getDocumentElement();
        if (!"0".equals(tag(root, "resultCode"))) {
            throw new IllegalStateException("복지서비스 오류: " + tag(root, "resultMessage"));
        }
        if (tag(root, "servNm").isBlank()) {
            return Optional.empty();
        }
        return Optional.of(new OfficialInfo(productId, "한국사회보장정보원 중앙부처 복지서비스",
                servId,
                tag(root, "servNm"),
                tag(root, "jurMnofNm"),
                tag(root, "wlfareInfoOutlCn"),
                tag(root, "tgtrDtlCn") + "\n" + tag(root, "slctCritCn"),
                tag(root, "alwServCn"),
                "",
                "https://www.bokjiro.go.kr/ssis-tbu/twataa/wlfareInfo/moveTWAT52011M.do?wlfareInfoId=" + servId,
                tag(root, "crtrYr") + "년 기준"));
    }

    /* ---------- 온통청년 청년정책 ---------- */

    /** 이름으로 찾고, 같은 이름이 여러 건이면 주관 기관이 맞는 것 중 가장 최근에 수정된 것을 쓴다 */
    public Optional<OfficialInfo> youthPolicy(String productId, String policyName, String org) {
        String body = webClient.get()
                .uri(u -> u.scheme("https").host("www.youthcenter.go.kr")
                        .path("/go/ythip/getPlcy")
                        .queryParam("apiKeyNm", youthCenterKey)
                        .queryParam("pageNum", 1)
                        .queryParam("pageSize", 20)
                        .queryParam("rtnType", "json")
                        .queryParam("plcyNm", policyName)
                        .build())
                .retrieve()
                .bodyToMono(String.class)
                .block(timeout());
        JsonNode list = read(body).path("result").path("youthPolicyList");
        return StreamSupport.stream(list.spliterator(), false)
                .filter(p -> org.equals(p.path("sprvsnInstCdNm").asText()))
                .filter(p -> p.path("plcyNm").asText().replace(" ", "").contains(policyName))
                .max(Comparator.comparing(p -> p.path("lastMdfcnDt").asText()))
                .map(p -> new OfficialInfo(productId, "온통청년 청년정책 정보",
                        p.path("plcyNo").asText(),
                        p.path("plcyNm").asText(),
                        p.path("sprvsnInstCdNm").asText(),
                        p.path("plcyExplnCn").asText(),
                        "만 " + p.path("sprtTrgtMinAge").asText() + "~" + p.path("sprtTrgtMaxAge").asText() + "세. "
                                + p.path("earnEtcCn").asText() + " " + p.path("addAplyQlfcCndCn").asText(),
                        p.path("plcySprtCn").asText(),
                        p.path("aplyYmd").asText(),
                        firstNonBlank(p.path("aplyUrlAddr").asText(), p.path("refUrlAddr1").asText(),
                                "https://www.youthcenter.go.kr"),
                        p.path("lastMdfcnDt").asText().replace('-', '.').substring(0, 10)));
    }

    /* ---------- 도우미 ---------- */

    private JsonNode read(String body) {
        try {
            return objectMapper.readTree(body);
        } catch (Exception e) {
            throw new IllegalStateException("응답을 읽을 수 없음: " + (body == null ? "" : body.substring(0, Math.min(100, body.length()))));
        }
    }

    private Duration timeout() {
        return Duration.ofSeconds(timeoutSeconds);
    }

    private static String tag(Element root, String name) {
        var nodes = root.getElementsByTagName(name);
        if (nodes.getLength() == 0) {
            return "";
        }
        return nodes.item(0).getTextContent()
                .replace("\r", "\n")
                .replace("&rarr;", "→")
                .strip();
    }

    /** 20260508160139 → 2026.05.08 */
    private static String dotDate(String v) {
        return v != null && v.length() >= 8 ? v.substring(0, 4) + "." + v.substring(4, 6) + "." + v.substring(6, 8) : "";
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.strip();
            }
        }
        return "";
    }
}
