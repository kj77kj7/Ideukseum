package com.capstone.benefit.chat;

import com.capstone.benefit.model.EmploymentType;
import com.capstone.benefit.model.Evaluation;
import com.capstone.benefit.model.Exclusion;
import com.capstone.benefit.model.Product;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.UserProfile;
import com.capstone.benefit.service.ProductCatalog;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 챗봇 답변의 재료를 만든다.
 * <p>
 * 계산 결과 · 빠진 조건 · 중복 가입 · 제외 이유처럼 정답이 정해진 답변은 여기서 문장을 직접 만든다.
 * 숫자를 틀리면 안 되는 답변을 AI에 맡기지 않기 위해서다.
 * 그 밖의 자유 질문은 LLM이 답하고, 여기서는 그때 줄 '현재 상황' 문장만 만든다.
 */
@Component
public class ChatContext {

    /** 사용자가 줄여 부르는 이름 → 제도 id */
    private static final Map<String, String> ALIASES = Map.of(
            "미래적금", "youth-future",
            "도약", "youth-future",
            "내일저축", "youth-tomorrow",
            "희망저축", "hope-savings",
            "주택드림", "housing-dream",
            "청약", "housing-dream",
            "월세", "youth-rent",
            "구직촉진", "job-seeking",
            "국민취업", "job-seeking",
            "근로장려", "eitc");

    /** 공식 안내로 확인된 중복 제한만 적는다 */
    private static final String OFFICIAL_CONFLICT =
            "청년미래적금과 청년도약계좌는 동시에 보유할 수 없어요 (금융위원회 안내).";

    private final ProductCatalog catalog;
    private final String catalogSummary;

    public ChatContext(ProductCatalog catalog) {
        this.catalog = catalog;
        this.catalogSummary = buildCatalogSummary();
    }

    /** 시스템 프롬프트의 제도 목록. BenefitContextAdvisor가 넣는다 */
    public String catalogSummary() {
        return catalogSummary;
    }

    /* ---------- 서버가 직접 만드는 답변 ---------- */

    /**
     * 계산 결과 요약. 평소에는 AI가 사용자 질문에 맞춰 답하고, 이 문장은 AI 호출이 실패했을 때 대신 쓴다.
     *
     * @param previous 같은 대화의 직전 계산 결과 (처음 계산이면 null)
     */
    public String resultReply(RecommendResponse r, RecommendResponse previous) {
        StringBuilder sb = new StringBuilder();
        if (previous != null) {
            sb.append("조건을 바꿔 다시 계산했어요 (").append(profileDiff(previous.profile(), r.profile())).append(").\n\n");
        }
        List<Evaluation> picked = r.bundle().items();
        List<String> pickedNames = picked.stream().map(Evaluation::name).toList();

        if (picked.isEmpty()) {
            sb.append("지금 조건에서는 정부 지원금을 받을 수 있는 제도를 찾지 못했어요.\n\n");
            r.exclusions().stream().limit(2).forEach(x ->
                    sb.append("- **").append(x.name()).append("**: ").append(x.reasons().get(0)).append('\n'));
            noAmountLine(r).ifPresent(line -> sb.append('\n').append(line).append('\n'));
            sb.append("\n저축여력이나 소득을 바꿔 말씀해 주시면 다시 계산해 드릴게요.");
            return sb.toString();
        }

        sb.append(previous == null ? "계산했어요. " : "").append("공식 안내 기준으로 받을 수 있는 정부 지원금은 **")
                .append(amountText(r.bundle().totalSupport(), picked.stream().anyMatch(Evaluation::upTo)))
                .append("**이에요.\n\n");
        for (Evaluation e : picked) {
            sb.append("- **").append(e.name()).append("** ").append(amountText(e)).append(" · ").append(depositText(e)).append('\n');
        }
        sb.append('\n');

        r.evaluations().stream()
                .filter(e -> e.supportTotal() > 0 && !pickedNames.contains(e.name()))
                .findFirst()
                .ifPresent(e -> sb.append(josa(e.name(), "은", "는")).append(" 저축여력이 부족해서 이번 조합에서는 뺐어요.\n"));
        noAmountLine(r).ifPresent(line -> sb.append(line).append('\n'));

        if (r.profile().goalMonths() >= ProfileDraft.GOAL_UNSET) {
            sb.append("쓸 시점을 정하지 않으셔서 기간 제한 없이 만기까지 유지한다고 보고 계산했어요.\n");
        }
        sb.append("은행 이자는 은행마다 달라 금액에 넣지 않았어요. 오른쪽 비교표에서 제도를 누르면 계산 근거를 볼 수 있어요.");
        return sb.toString();
    }

    /** 자격은 되지만 공시된 금액이 없는 제도(금리 · 소득공제형)를 한 줄로 알린다 */
    private static Optional<String> noAmountLine(RecommendResponse r) {
        return r.evaluations().stream()
                .filter(e -> e.supportTotal() == 0 && !e.otherBenefits().isEmpty())
                .findFirst()
                .map(e -> e.name() + "도 가입할 수 있어요. 정부 지원금 대신 "
                        + String.join(", ", e.otherBenefits()) + " 혜택이 있어요.");
    }

    private static String profileDiff(UserProfile a, UserProfile b) {
        List<String> diff = new ArrayList<>();
        if (!a.age().equals(b.age())) diff.add("나이 %d세 → %d세".formatted(a.age(), b.age()));
        if (!a.annualIncome().equals(b.annualIncome())) diff.add("연소득 %,d → %,d만원".formatted(a.annualIncome(), b.annualIncome()));
        if (a.employmentType() != b.employmentType()) diff.add(a.employmentType().getLabel() + " → " + b.employmentType().getLabel());
        if (!a.monthlySaving().equals(b.monthlySaving())) diff.add("월 저축 %d → %d만원".formatted(a.monthlySaving(), b.monthlySaving()));
        if (!a.goalMonths().equals(b.goalMonths())) diff.add("목표 시점 " + goalText(a.goalMonths()) + " → " + goalText(b.goalMonths()));
        return String.join(", ", diff);
    }

    public String missingReply(ProfileDraft draft) {
        String known = draft.known().isEmpty() ? "" : String.join(" · ", draft.known()) + "까지 확인했어요. ";
        return known + "계산하려면 **" + String.join(", ", draft.missing()) + "**도 알려 주세요.\n\n"
                + "예) " + example(draft) + "\n\n"
                + "모은 돈을 쓸 시점은 몰라도 괜찮아요. 말씀하지 않으면 기간 제한 없이 계산해요.";
    }

    /** 빠진 항목만 골라 예시 문장을 만든다 */
    private static String example(ProfileDraft draft) {
        List<String> ex = new ArrayList<>();
        if (draft.age() == null) ex.add("27살");
        if (draft.employmentType() == null) ex.add("정규직(계약직 · 프리랜서 · 구직 중 · 학생)");
        if (draft.annualIncome() == null) ex.add("연봉 3,000만원");
        if (draft.monthlySaving() == null) ex.add("한 달에 30만원 저축 가능");
        return String.join(", ", ex);
    }

    private static String goalText(int months) {
        return months >= ProfileDraft.GOAL_UNSET ? "미정" : months + "개월";
    }

    /**
     * 제도 이름이 들어간 질문 중 정답이 정해진 것(왜 빠졌는지, 두 제도 중복 가입)은 서버가 바로 답한다.
     * 해당하지 않으면 null.
     */
    public String productReply(String message, RecommendResponse current) {
        String m = message.replace(" ", "");
        List<Product> mentioned = mentionedProducts(message);

        if (mentioned.size() == 1 && current != null && m.matches(".*(왜|이유|빠졌|빠진|제외|추천안|안나와|안돼|안되).*")) {
            return whyReply(mentioned.get(0), current);
        }

        if (mentioned.size() >= 2 && m.matches(".*(같이|함께|중복|동시|둘다).*")) {
            String pair = mentioned.stream().map(Product::name).collect(Collectors.joining(", "));
            return "**" + pair + "**를 함께 가입할 수 있는지에 대한 공식 안내 정보가 없어요. "
                    + "이득셈은 공식 안내에 적힌 중복 제한만 반영하기 때문에, 이 조합은 제한 없이 계산했어요.\n\n"
                    + "가입 전에 운영기관(복지로 129, 금융위원회 1332 등)에 꼭 확인해 주세요.";
        }
        return null;
    }

    /**
     * DB가 없어 자주 묻는 질문 매칭을 못 쓸 때의 예비 규칙. 키워드로 의도를 고른다.
     */
    public String intentByKeyword(String message) {
        String m = message.replace(" ", "");
        if (m.matches("^(안녕|하이|헬로|반가|처음|hi|hello).{0,10}$")) {
            return "GREETING";
        }
        if (mentionedProducts(message).isEmpty() && m.matches(".*(어떤|무슨|뭐|무엇|목록|종류).*(제도|상품|혜택).*")) {
            return "LIST";
        }
        return null;
    }

    /** 자주 묻는 질문의 의도별 답변 */
    public String intentReply(String intent) {
        return switch (intent) {
            case "GREETING" -> "안녕하세요! 이득셈이에요. 받을 수 있는 지원제도와 정책금융상품을 찾아 **공식 안내 기준 정부 지원금**을 계산해 드려요.\n\n"
                    + "나이, 연소득, 고용형태, 월 저축여력을 편하게 말씀해 주세요. 모은 돈을 쓸 시점은 몰라도 괜찮아요.\n"
                    + "예) 27살 정규직, 연봉 2,800만원, 월 50만원 저축 가능, 3년 뒤에 쓸 돈";
            case "HOW" -> "아래 네 가지만 알려 주시면 바로 계산해 드려요.\n\n"
                    + "- **나이**\n- **연소득** (소득이 없으면 없다고)\n- **고용형태** (정규직 · 계약직 · 프리랜서 · 구직자 · 학생)\n"
                    + "- **한 달에 저축할 수 있는 금액**\n\n모은 돈을 언제 쓸지(예: 3년 뒤)도 알려 주시면 만기 전에 해지해야 할 위험까지 알려 드려요. 몰라도 계산은 돼요.\n\n"
                    + "한 번에 말해도 되고, 나눠서 말해도 돼요. 계산이 끝나면 오른쪽 비교표에서 제도별 근거를 볼 수 있어요.";
            case "PRIVACY" -> "이득셈은 **계좌 연동이나 본인인증 없이** 위 조건만으로 계산해요.\n\n"
                    + "- 입력한 조건은 이번 상담 계산에만 쓰고, 서버를 다시 켜면 사라져요.\n"
                    + "- 주민번호 · 전화번호 · 계좌번호를 입력하면 AI에 보내기 전에 *로 가려요.\n"
                    + "- 그런 정보는 상담에 필요하지 않으니 입력하지 않으셔도 돼요.";
            case "CONFLICT" -> "공식 안내로 확인된 중복 제한은 이것뿐이에요.\n\n- " + OFFICIAL_CONFLICT
                    + "\n\n이득셈이 비교하는 다른 제도끼리는 중복 제한에 대한 공식 안내 정보가 없어서 제한 없이 계산해요. "
                    + "가입 전에 운영기관에 확인해 주세요.";
            case "LIST" -> listReply();
            default -> null;
        };
    }

    private String listReply() {
        StringBuilder sb = new StringBuilder("지금은 이런 제도를 비교해요.\n\n");
        catalog.findAll().forEach(p -> sb.append("- **").append(p.name()).append("** (").append(p.type().getLabel()).append(") ")
                .append(p.summary()).append('\n'));
        sb.append("\n공식 안내에 적힌 정부 지원금(기여금 · 매칭 · 수당 · 장려금)이 얼마인지 계산해요.");
        return sb.toString();
    }

    private String whyReply(Product p, RecommendResponse r) {
        Optional<Exclusion> ex = r.exclusions().stream().filter(x -> x.productId().equals(p.id())).findFirst();
        if (ex.isPresent()) {
            return josa(p.name(), "은", "는") + " 자격 조건에 해당하지 않아서 빠졌어요.\n\n"
                    + ex.get().reasons().stream().map(s -> "- " + s).collect(Collectors.joining("\n"));
        }
        Optional<Evaluation> picked = r.bundle().items().stream().filter(e -> e.productId().equals(p.id())).findFirst();
        if (picked.isPresent()) {
            Evaluation e = picked.get();
            return josa(p.name(), "은", "는") + " 추천 조합에 들어 있어요. 정부 지원금 **" + amountText(e) + "**, " + depositText(e) + "이에요.";
        }
        return r.evaluations().stream().filter(e -> e.productId().equals(p.id())).findFirst()
                .map(e -> e.supportTotal() == 0
                        ? josa(p.name(), "은", "는") + " 공시된 정부 지원금이 없어 조합 금액에 넣지 않았어요. 대신 "
                                + String.join(", ", e.otherBenefits()) + " 혜택이 있어요."
                        : josa(p.name(), "은", "는") + " 저축여력이 부족해서 이번 조합에서는 뺐어요.\n\n단독으로 가입한다면 정부 지원금은 **"
                                + amountText(e) + "**(" + depositText(e) + ")이에요. 비교표에서 눌러 보면 계산 근거를 볼 수 있어요.")
                .orElse(josa(p.name(), "은", "는") + " 이번 계산 대상에 없어요.");
    }

    /* ---------- LLM에 주는 현재 상황 ---------- */

    public String state(ProfileDraft draft, RecommendResponse current, String userMessage) {
        return state(draft, current, null, userMessage, false);
    }

    /**
     * AI가 사용자 질문에 맞춰 답할 수 있도록, 서버가 확인한 사실을 모아 시스템 프롬프트의 {state}에 넣는다.
     * 숫자는 모두 계산 엔진이 만든 값이고, AI는 이 중에서 질문에 맞는 것을 골라 설명만 한다.
     *
     * @param previous       조건이 바뀌기 전의 계산 결과 (없으면 null)
     * @param justCalculated 이번 메시지로 계산을 새로 했는지
     */
    public String state(ProfileDraft draft, RecommendResponse current, RecommendResponse previous,
                        String userMessage, boolean justCalculated) {
        List<String> lines = new ArrayList<>();
        if (justCalculated && current != null) {
            lines.add("사용자가 방금 조건을 말해 서버가 새로 계산했다"
                    + (previous != null ? " (바뀐 조건: " + profileDiff(previous.profile(), current.profile()) + ")" : "")
                    + ". 첫 문장에서 추천 조합의 정부 지원금 합계를 아래 표기 그대로 알려 준다."
                    + " 그다음 사용자의 말에 담긴 바람(예: 금액 순위, 기간, 월 납입 한도)이 있으면 아래 계산 결과에서 그에 맞는 사실을 골라 설명한다.");
        }
        List<Product> mentioned = mentionedProducts(userMessage);
        if (!mentioned.isEmpty()) {
            lines.add("사용자가 물은 제도에 대한 사실:");
            mentioned.forEach(p -> lines.add("- " + productFact(p, current)));
        }

        if (current != null) {
            lines.addAll(resultFacts(current));
            lines.add("조건을 바꿔 다시 계산하려면 바뀐 값만 말하면 된다고 안내할 수 있다.");
        } else if (!draft.isEmpty()) {
            lines.add("지금까지 들은 조건: " + String.join(", ", draft.known()));
            lines.add("아직 모르는 조건: " + String.join(", ", draft.missing())
                    + ". 이 조건이 없어 아직 자격 판정과 금액 계산을 하지 못했다. 금액은 말하지 않는다.");
            lines.add("사용자의 말에 지금 정보와 제도 목록으로 답할 수 있는 부분이 있으면 먼저 답하고, 정확한 계산을 위해 모르는 조건을 자연스럽게 묻는다.");
        } else {
            lines.add("아직 사용자 조건을 모른다. 계산하려면 나이, 연소득, 고용형태, 월 저축여력이 필요하다.");
        }
        lines.add("모은 돈을 쓸 시점은 선택 사항이다. 말하지 않으면 기간 제한 없이 만기 기준으로 계산한다.");
        lines.add("확인된 중복 제한: " + OFFICIAL_CONFLICT + " 그 밖의 제도 사이 중복 제한은 공식 정보가 없다.");
        lines.add("금액이나 자격은 위 사실로만 말하고 추측하지 않는다. 제도 설명은 관련 안내문을 근거로 한다.");
        return String.join("\n", lines);
    }

    /** 계산 결과 전체를 사실 목록으로 만든다. 한 달 평균 지원금처럼 AI가 직접 나눠야 할 숫자도 미리 계산해 둔다 */
    private static List<String> resultFacts(RecommendResponse r) {
        List<String> lines = new ArrayList<>();
        UserProfile p = r.profile();
        lines.add("계산에 쓴 조건: %d세, %s, %s, 월 저축여력 %d만원, 쓸 시점 %s".formatted(
                p.age(), p.employmentType().getLabel(),
                p.annualIncome() == 0 ? "소득 없음" : "연소득 %,d만원".formatted(p.annualIncome()),
                p.monthlySaving(), p.goalMonths() >= ProfileDraft.GOAL_UNSET ? "미정(기간 제한 없이 계산)" : p.goalMonths() + "개월 후"));
        lines.add("추천 조합(월 저축여력 안에서 정부 지원금이 큰 순서로 담음): 정부 지원금 합계 %s, %s".formatted(
                amountText(r.bundle().totalSupport(), r.bundle().items().stream().anyMatch(Evaluation::upTo)),
                r.bundle().items().isEmpty() ? "추천 없음"
                        : r.bundle().items().stream().map(e -> e.name() + " " + amountText(e) + "(" + depositText(e) + ")")
                        .collect(Collectors.joining(", "))));
        lines.add("자격이 되는 제도별 결과 (저축여력 전부를 그 제도에 넣는다고 가정한 단독 계산):");
        for (Evaluation e : r.evaluations()) {
            StringBuilder sb = new StringBuilder("- ").append(e.name()).append(" (").append(e.typeLabel()).append("): ");
            if (e.supportTotal() > 0) {
                sb.append("정부 지원금 ").append(amountText(e)).append(" = ").append(e.supportDetail());
                if (e.termMonths() > 1) {
                    sb.append(", 지원 기간 ").append(e.termMonths()).append("개월, 한 달 평균 ")
                            .append(man(Math.round((double) e.supportTotal() / e.termMonths())));
                } else {
                    sb.append(", 한 번에 지급");
                }
                if (e.monthlyDeposit() > 0) {
                    sb.append(", 본인 납입 ").append(depositText(e)).append(" (원금 ").append(man(e.principal())).append(")");
                }
            } else {
                sb.append("공시된 정부 지원금 없음");
            }
            if (!e.otherBenefits().isEmpty()) {
                sb.append(", 그 밖의 혜택: ").append(String.join(", ", e.otherBenefits()));
            }
            lines.add(sb.toString());
        }
        if (!r.exclusions().isEmpty()) {
            lines.add("자격 미달: " + r.exclusions().stream()
                    .map(x -> x.name() + "(" + x.reasons().get(0) + ")").collect(Collectors.joining(", ")));
        }
        lines.add("은행 이자는 은행마다 달라 금액에 넣지 않았다.");
        return lines;
    }

    private String productFact(Product p, RecommendResponse r) {
        String base = catalogLine(p);
        if (r == null) {
            return base;
        }
        Optional<Exclusion> ex = r.exclusions().stream().filter(x -> x.productId().equals(p.id())).findFirst();
        if (ex.isPresent()) {
            return base + " → 이 사용자는 자격 미달: " + String.join(", ", ex.get().reasons());
        }
        Optional<Evaluation> inBundle = r.bundle().items().stream().filter(e -> e.productId().equals(p.id())).findFirst();
        if (inBundle.isPresent()) {
            Evaluation e = inBundle.get();
            return base + " → 추천 조합에 포함: 정부 지원금 %s (%s), %s".formatted(amountText(e), e.supportDetail(), depositText(e));
        }
        return r.evaluations().stream().filter(e -> e.productId().equals(p.id())).findFirst()
                .map(e -> e.supportTotal() == 0
                        ? base + " → 자격은 되지만 공시된 정부 지원금이 없음. 혜택: " + String.join(", ", e.otherBenefits())
                        : base + " → 자격은 되지만 저축여력이 부족해 추천에서 제외 (단독 가입 시 정부 지원금 %s)".formatted(amountText(e)))
                .orElse(base);
    }

    /** 질문에 나온 제도 id. 안내문 검색 필터에 쓴다 */
    public List<String> mentionedProductIds(String message) {
        return mentionedProducts(message).stream().map(Product::id).toList();
    }

    private List<Product> mentionedProducts(String message) {
        String m = message.replace(" ", "");
        List<Product> found = new ArrayList<>();
        for (Product p : catalog.findAll()) {
            if (m.contains(p.name().replace(" ", ""))) {
                found.add(p);
            }
        }
        ALIASES.forEach((alias, id) -> {
            if (m.contains(alias)) {
                catalog.findById(id).filter(p -> !found.contains(p)).ifPresent(found::add);
            }
        });
        return found;
    }

    /* ---------- 공통 ---------- */

    private String buildCatalogSummary() {
        return catalog.findAll().stream()
                .map(p -> "- " + catalogLine(p))
                .collect(Collectors.joining("\n"));
    }

    private String catalogLine(Product p) {
        String jobs = p.allowedEmployment().size() == EmploymentType.values().length ? "고용형태 무관"
                : p.allowedEmployment().stream().map(EmploymentType::getLabel).collect(Collectors.joining("/"));
        String age = p.maxAge() >= 200 ? "나이 제한 없음" : "%d~%d세".formatted(p.minAge(), p.maxAge());
        return "%s(%s): %s, 연소득 %,d만원 이하(%s), %s".formatted(p.name(), p.type().getLabel(),
                age, p.maxIncome(), p.incomeBasis(), jobs);
    }

    /** 받침이 있으면 withBatchim, 없으면 without을 붙인다. 한글이 아니면 받침 없음으로 본다. */
    static String josa(String word, String withBatchim, String without) {
        char last = word.charAt(word.length() - 1);
        boolean batchim = last >= 0xAC00 && last <= 0xD7A3 && (last - 0xAC00) % 28 != 0;
        return word + (batchim ? withBatchim : without);
    }

    private static String depositText(Evaluation e) {
        return e.monthlyDeposit() > 0 ? "월 %s × %d개월 납입".formatted(man(e.monthlyDeposit()), e.termMonths()) : "납입 없음";
    }

    public static String amountText(Evaluation e) {
        return amountText(e.supportTotal(), e.upTo());
    }

    public static String amountText(long won, boolean upTo) {
        return (upTo ? "최대 " : "") + man(won);
    }

    public static String man(long won) {
        if (Math.abs(won) < 10_000) {
            return "%,d원".formatted(won);
        }
        double m = won / 10_000.0;
        return Math.abs(m) >= 100 ? "%,d만원".formatted(Math.round(m)) : "%.1f만원".formatted(m).replace(".0만원", "만원");
    }
}
