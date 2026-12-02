package com.capstone.benefit.service;

import com.capstone.benefit.model.EmploymentType;
import com.capstone.benefit.model.MatchTier;
import com.capstone.benefit.model.Product;
import com.capstone.benefit.model.ProductType;
import org.springframework.stereotype.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.capstone.benefit.model.EmploymentType.CONTRACT;
import static com.capstone.benefit.model.EmploymentType.FREELANCE;
import static com.capstone.benefit.model.EmploymentType.JOB_SEEKER;
import static com.capstone.benefit.model.EmploymentType.REGULAR;

/**
 * 통합 DB를 대신하는 인메모리 카탈로그.
 * <p>
 * 나이 · 소득 기준, 지원금, 납입 한도는 공공 API 공식 안내(2026.12 확인)의 문장을 계산용 숫자로 옮긴 값이다.
 * 공식 안내에 없는 값(은행 기본금리, 중도해지 금리, 신청 소요 시간, 중복 가입 규칙)은 항목을 두지 않는다.
 * <p>
 * 가구 소득 기준은 1인 가구로 보고 2026년 기준중위소득(1인 월 2,564,238원, 보건복지부 고시)으로 연소득(만원)으로 바꿨다.
 */
@Component
public class ProductCatalog {

    /** 2026년 1인 가구 기준중위소득을 연소득(만원)으로 바꾼 값. 소수점은 버린다 */
    static final int MEDIAN_50 = 1538;
    static final int MEDIAN_60 = 1846;
    static final int MEDIAN_120 = 3692;
    static final int MEDIAN_200 = 6154;

    /** API 호출이 실패했을 때 보여 줄 참고 금리 (금융상품한눈에 2026.11 공시 12개월 적금 기본금리 평균) */
    public static final double DEFAULT_MARKET_RATE = 2.86;

    private static final Set<EmploymentType> WORKING = EnumSet.of(REGULAR, CONTRACT, FREELANCE);
    private static final Set<EmploymentType> ALL = EnumSet.allOf(EmploymentType.class);

    private final List<Product> products = buildProducts();
    private volatile double marketRate = DEFAULT_MARKET_RATE;

    /** PublicDataService가 금융상품한눈에에서 받은 평균 금리로 바꾼다. 화면 참고용이고 계산에는 쓰지 않는다 */
    public void updateMarketRate(double rate) {
        this.marketRate = rate;
    }

    public double marketRate() {
        return marketRate;
    }

    private static List<Product> buildProducts() {
        return List.of(
            // 청년도약계좌는 2025.12.31 비과세 일몰로 신규 가입이 중단되고 청년미래적금으로 재편됨 (온통청년 API)
            builder("youth-future", "청년미래적금", "금융위원회", ProductType.POLICY_SAVINGS)
                    .summary("3년 만기 적금. 납입액의 6%(우대형 12%)를 정부기여금으로 지급하고 이자소득 비과세")
                    .age(19, 34).income(0, MEDIAN_200, "총급여 7,500만원 이하 · 가구 기준중위소득 200% 이하(1인 가구 연 6,154만원)")
                    .employment(WORKING)
                    .conditions("총급여 7,500만원 이하(또는 연매출 3억원 이하 소상공인)",
                            "가구소득 기준중위소득 200% 이하")
                    .savings(36, 0, 500_000)
                    .tiers(new MatchTier(MEDIAN_200, 0.06, 30_000))
                    .benefits("은행 이자는 별도 (취급 은행별 금리)", "이자소득 비과세", "우대형(중소기업 재직 · 총급여 3,600만원 이하 등)이면 정부기여금 12%")
                    .source("온통청년 청년정책 API (금융위원회)")
                    .build(),

            builder("youth-tomorrow", "청년내일저축계좌", "보건복지부", ProductType.POLICY_SAVINGS)
                    .summary("월 10만원 이상 저축하면 정부가 월 30만원을 정액 매칭 (3년 유지 시 전액 지급)")
                    .age(15, 39).income(120, MEDIAN_50, "가구 소득인정액 기준중위소득 50% 이하(1인 가구 연 1,538만원)")
                    .employment(WORKING)
                    .conditions("근로·사업소득 월 10만원 이상", "가구 소득인정액 기준중위소득 50% 이하",
                            "3년간 통장 유지 · 근로활동 지속 · 교육 이수 · 자금사용계획서 제출")
                    .savings(36, 100_000, 100_000)
                    .tiers(new MatchTier(MEDIAN_50, 3.0, 300_000))
                    .benefits("정책대상별 추가지원금 (생계급여 수급 청년 근로소득공제금 등)")
                    .source("한국사회보장정보원 중앙부처 복지서비스 API")
                    .build(),

            builder("hope-savings", "희망저축계좌 Ⅱ", "보건복지부", ProductType.POLICY_SAVINGS)
                    .summary("주거·교육급여 수급 · 차상위 가구가 월 10만원 이상 저축하면 정부지원금을 1년차 월 10만원부터 3년차 월 30만원까지 적립")
                    .age(0, 200).income(1, MEDIAN_50, "가구 소득인정액 기준중위소득 50% 이하(1인 가구 연 1,538만원)")
                    .employment(WORKING)
                    .conditions("주거·교육급여 수급 가구 또는 차상위 가구", "근로·사업소득 유지",
                            "3년간 근로활동 · 통장 유지 · 교육 10시간 이수 · 자금사용계획서 제출")
                    .savings(36, 100_000, 100_000)
                    .supportByYear(100_000L, 200_000L, 300_000L)
                    .benefits("정책대상별 추가지원금 (내일키움장려금 등)")
                    .source("한국사회보장정보원 중앙부처 복지서비스 API")
                    .build(),

            // 금리는 '최대 연 4.5%'만 공시되어 금액 대신 혜택 문장으로 보여 준다
            builder("housing-dream", "청년주택드림청약통장", "국토교통부", ProductType.POLICY_SAVINGS)
                    .summary("무주택 청년 청약통장. 최대 연 4.5% 금리, 당첨 시 청년주택드림 대출 연계")
                    .age(19, 34).income(0, 5000, "직전년도 신고소득 연 5,000만원 이하")
                    .employment(ALL)
                    .conditions("무주택자", "직전년도 신고소득 연 5,000만원 이하")
                    .savings(0, 0, 1_000_000)
                    .benefits("금리 최대 연 4.5%", "무주택 세대주 소득공제 (연 300만원 한도 40%)",
                            "당첨 시 분양가 80%까지 청년주택드림 대출 연계")
                    .source("온통청년 청년정책 API (국토교통부)")
                    .build(),

            builder("youth-rent", "청년월세 지원", "국토교통부", ProductType.CASH_SUPPORT)
                    .summary("부모와 떨어져 사는 무주택 청년에게 월 최대 20만원을 최대 24개월간 지원")
                    .age(19, 34).income(0, MEDIAN_60, "청년 독립가구 기준중위소득 60% 이하(1인 가구 연 1,846만원)")
                    .employment(ALL)
                    .conditions("부모와 별도 거주 무주택", "원가구(부모 포함) 기준중위소득 100% 이하",
                            "보증금 5천만원 · 월세 60만원 이하 주택")
                    .cash(200_000, 24)
                    .source("행정안전부 공공서비스(혜택) 정보 API · 보조금24")
                    .build(),

            builder("job-seeking", "국민취업지원제도 구직촉진수당", "고용노동부", ProductType.CASH_SUPPORT)
                    .summary("구직활동 계획을 이행하는 동안 구직촉진수당을 월 60~100만원씩 6개월 지급 (Ⅰ유형)")
                    .age(15, 69).income(0, MEDIAN_60, "가구 기준중위소득 60% 이하(1인 가구 연 1,846만원)")
                    .youthIncome(34, MEDIAN_120)
                    .employment(EnumSet.of(JOB_SEEKER))
                    .conditions("가구 기준중위소득 60% 이하 (15~34세 청년 선발형 120% 이하)",
                            "재산 4억원 이하 (15~34세 청년 5억원 이하)", "구직활동계획 이행")
                    .cash(600_000, 6)
                    .source("행정안전부 공공서비스(혜택) 정보 API · 보조금24")
                    .build(),

            // 지급액이 소득에 따라 달라지므로 BenefitCalculator에서 국세청 산정식으로 계산한다
            builder("eitc", "근로장려금", "국세청", ProductType.CASH_SUPPORT)
                    .summary("일은 하지만 소득이 적은 가구에 연 1회 지급. 단독가구 최대 165만원")
                    .age(0, 200).income(1, 2199, "단독가구 연간 총소득 2,200만원 미만")
                    .employment(ALL)
                    .conditions("단독가구 기준 (배우자 · 부양자녀 · 70세 이상 부모 없음)",
                            "근로·사업·종교인 소득 있음", "가구 재산 2억4천만원 미만")
                    .cash(0, 1)
                    .source("행정안전부 공공서비스(혜택) 정보 API · 보조금24")
                    .build()
        );
    }

    public List<Product> findAll() {
        return products;
    }

    public Optional<Product> findById(String id) {
        return products.stream().filter(p -> p.id().equals(id)).findFirst();
    }

    private static Builder builder(String id, String name, String provider, ProductType type) {
        return new Builder(id, name, provider, type);
    }

    private static final class Builder {
        private final String id;
        private final String name;
        private final String provider;
        private final ProductType type;
        private String summary = "";
        private int minAge;
        private int maxAge;
        private int minIncome;
        private int maxIncome;
        private String incomeBasis = "";
        private int youthMaxAge;
        private int youthMaxIncome;
        private Set<EmploymentType> employment = ALL;
        private List<String> conditions = List.of();
        private int termMonths;
        private long monthlyMin;
        private long monthlyMax;
        private List<MatchTier> tiers = List.of();
        private List<Long> supportByYear = List.of();
        private long cashPerMonth;
        private int cashMonths;
        private List<String> benefits = List.of();
        private String source = "";

        private Builder(String id, String name, String provider, ProductType type) {
            this.id = id;
            this.name = name;
            this.provider = provider;
            this.type = type;
        }

        Builder summary(String v) { summary = v; return this; }
        Builder age(int min, int max) { minAge = min; maxAge = max; return this; }
        Builder income(int min, int max, String basis) { minIncome = min; maxIncome = max; incomeBasis = basis; return this; }
        Builder youthIncome(int age, int max) { youthMaxAge = age; youthMaxIncome = max; return this; }
        Builder employment(Set<EmploymentType> v) { employment = v; return this; }
        Builder conditions(String... v) { conditions = List.of(v); return this; }
        Builder tiers(MatchTier... v) { tiers = List.of(v); return this; }
        Builder supportByYear(Long... v) { supportByYear = List.of(v); return this; }
        Builder benefits(String... v) { benefits = List.of(v); return this; }
        Builder source(String v) { source = v; return this; }

        Builder savings(int term, long min, long max) {
            this.termMonths = term;
            this.monthlyMin = min;
            this.monthlyMax = max;
            return this;
        }

        Builder cash(long perMonth, int months) {
            this.cashPerMonth = perMonth;
            this.cashMonths = months;
            this.termMonths = months;
            return this;
        }

        Product build() {
            return new Product(id, name, provider, type, summary,
                    minAge, maxAge, minIncome, maxIncome, incomeBasis, youthMaxAge, youthMaxIncome, employment, conditions,
                    termMonths, monthlyMin, monthlyMax, tiers, supportByYear,
                    cashPerMonth, cashMonths, benefits, source);
        }
    }
}
