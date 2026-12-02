package com.capstone.benefit.chat;

import com.capstone.benefit.model.EmploymentType;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 사용자 문장에서 조건 5개를 규칙으로 뽑는다.
 * <p>
 * 작은 로컬 모델에 추출을 맡기면 빠진 값을 지어내서 계산해 버리기 때문에,
 * 숫자가 들어가는 판단은 전부 코드가 하고 LLM은 문장만 만든다.
 * 금액 단위는 만원.
 */
@Component
public class SlotExtractor {

    /** 2,800 · 2800만 · 3천 · 3천만원 · 1억2천 · 3.5천 */
    private static final String AMOUNT = "([\\d,.]+\\s*억\\s*[\\d,.]*\\s*천?|[\\d,.]+\\s*천|[\\d,.]+)\\s*(?:만\\s*원?|만)?";

    private static final Pattern AGE = Pattern.compile("(?:만\\s*)?(\\d{2})\\s*(?:살|세)");
    /** "20대 후반" → 28. 정확한 나이는 아니지만 자격 기준(만 34세 이하 등)을 판단하기에는 충분하다 */
    private static final Pattern AGE_RANGE = Pattern.compile("([1-6])0\\s*대\\s*(초|중|후)\\s*반?");
    private static final Pattern INCOME_YEAR = Pattern.compile("(?:연봉|연소득|연\\s*수입|소득|수입)\\s*(?:은|이|는)?\\s*(?:약|대략|한)?\\s*" + AMOUNT);
    private static final Pattern INCOME_MONTH = Pattern.compile("(?:월급|월\\s*소득|월\\s*수입|실수령)\\s*(?:은|이|는)?\\s*(?:약|대략|한)?\\s*" + AMOUNT);
    private static final Pattern NO_INCOME = Pattern.compile("(?:소득|수입|월급|연봉)\\S*\\s*(?:은|이|는)?\\s*(?:없|0\\s*원|제로)");
    private static final Pattern SAVING_MONTH = Pattern.compile("(?:월(?!\\s*(?:급|세|소득|수입))|한\\s*달\\s*(?:에)?|매달|매월)\\s*(?:약|대략|한)?\\s*" + AMOUNT);
    private static final Pattern SAVING_VERB = Pattern.compile("([\\d,.]+)\\s*만\\s*원?\\s*(?:정도|씩|쯤)?\\s*(?:은|는|을|를)?\\s*(?:저축|모으|모을|모아|적금|저금|넣)");
    private static final Pattern GOAL_YEAR = Pattern.compile("(\\d+(?:\\.5)?)\\s*년\\s*(?:정도\\s*)?(?:뒤|후|안|내|이내|쯤|뒤에|후에)");
    private static final Pattern GOAL_MONTH = Pattern.compile("(\\d+)\\s*개월\\s*(?:정도\\s*)?(?:뒤|후|안|내|이내|쯤)");
    private static final Pattern GOAL_UNKNOWN = Pattern.compile("미정|정해지지\\s*않|정하지\\s*않|아직\\s*모르|언제\\s*쓸지\\s*모르|정해진\\s*(?:건|게)?\\s*없|기간\\s*(?:은\\s*)?(?:상관\\s*없|무관)|언제든");

    public ProfileDraft extract(String text) {
        String t = text.replace('\n', ' ');
        return new ProfileDraft(age(t), income(t), employment(t), saving(t), goal(t));
    }

    private Integer age(String t) {
        Matcher m = AGE.matcher(t);
        while (m.find()) {
            int v = Integer.parseInt(m.group(1));
            if (v >= 15 && v <= 80) return v;
        }
        Matcher range = AGE_RANGE.matcher(t);
        if (range.find()) {
            int decade = Integer.parseInt(range.group(1)) * 10;
            return decade + switch (range.group(2)) {
                case "초" -> 2;
                case "중" -> 5;
                default -> 8;
            };
        }
        return null;
    }

    private Integer income(String t) {
        if (NO_INCOME.matcher(t).find()) return 0;
        Matcher month = INCOME_MONTH.matcher(t);
        if (month.find()) {
            Integer v = manwon(month.group(1));
            return v == null ? null : v * 12;
        }
        Matcher year = INCOME_YEAR.matcher(t);
        while (year.find()) {
            // "월 소득"은 위에서 처리했으므로 앞 글자가 '월'이면 건너뛴다
            if (year.start() > 0 && t.charAt(year.start() - 1) == '월') continue;
            Integer v = manwon(year.group(1));
            if (v != null) return v;
        }
        return null;
    }

    private Integer saving(String t) {
        Matcher m = SAVING_MONTH.matcher(t);
        while (m.find()) {
            Integer v = manwon(m.group(1));
            if (v != null && v <= 1000) return v;
        }
        Matcher verb = SAVING_VERB.matcher(t);
        if (verb.find()) return manwon(verb.group(1));
        return null;
    }

    private Integer goal(String t) {
        if (t.contains("내후년")) return 24;
        if (t.contains("내년")) return 12;
        if (t.contains("반년")) return 6;
        Matcher y = GOAL_YEAR.matcher(t);
        if (y.find()) return (int) Math.round(Double.parseDouble(y.group(1)) * 12);
        Matcher mo = GOAL_MONTH.matcher(t);
        if (mo.find()) return Integer.parseInt(mo.group(1));
        if (GOAL_UNKNOWN.matcher(t).find()) return 120;
        return null;
    }

    private EmploymentType employment(String t) {
        if (t.matches(".*(비정규직|계약직|인턴|파견직|기간제).*")) return EmploymentType.CONTRACT;
        if (t.matches(".*(정규직|직장인|회사원|회사\\s*다니|재직).*")) return EmploymentType.REGULAR;
        if (t.matches(".*(프리랜서|자영업|개인\\s*사업|사업자).*")) return EmploymentType.FREELANCE;
        if (t.matches(".*(구직|취준|취업\\s*준비|무직|백수|실업).*")) return EmploymentType.JOB_SEEKER;
        if (t.matches(".*(대학원생|대학생|학생|재학).*")) return EmploymentType.STUDENT;
        return null;
    }

    /** "2,800" → 2800, "3천" → 3000, "1억2천" → 12000, 원 단위로 쓴 큰 수는 만원으로 바꾼다 */
    static Integer manwon(String raw) {
        String s = raw.replace(",", "").replace(" ", "");
        try {
            double total = 0;
            int eok = s.indexOf('억');
            if (eok >= 0) {
                total += Double.parseDouble(s.substring(0, eok)) * 10_000;
                s = s.substring(eok + 1);
            }
            int cheon = s.indexOf('천');
            if (cheon >= 0) {
                total += (cheon == 0 ? 1 : Double.parseDouble(s.substring(0, cheon))) * 1_000;
                s = s.substring(cheon + 1);
            }
            if (!s.isEmpty()) {
                total += Double.parseDouble(s);
            }
            if (total >= 100_000) {
                total /= 10_000;
            }
            return (int) Math.round(total);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
