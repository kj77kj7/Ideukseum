package com.capstone.benefit;

import com.capstone.benefit.model.EmploymentType;
import com.capstone.benefit.model.Evaluation;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.UserProfile;
import com.capstone.benefit.service.RecommendService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"benefit.rag.load-on-startup=false", "benefit.api.load-on-startup=false"})
@ActiveProfiles("memory")
class RecommendServiceTest {

    @Autowired
    RecommendService service;

    @Test
    void 청년미래적금_정부기여금은_납입액의_6퍼센트로_36개월_계산한다() {
        RecommendResponse res = service.recommend(new UserProfile(29, 2800, EmploymentType.REGULAR, 50, 36));

        Evaluation future = find(res.evaluations(), "youth-future");
        assertThat(future.monthlyDeposit()).isEqualTo(500_000);
        assertThat(future.supportTotal()).isEqualTo(30_000L * 36);
        assertThat(res.bundle().monthlyDepositUsed()).isLessThanOrEqualTo(500_000);
    }

    @Test
    void 중위소득_50퍼센트_이하_청년은_내일저축계좌_월30만원_매칭을_받는다() {
        RecommendResponse res = service.recommend(new UserProfile(27, 1500, EmploymentType.REGULAR, 20, 36));

        Evaluation tomorrow = find(res.bundle().items(), "youth-tomorrow");
        assertThat(tomorrow.supportTotal()).isEqualTo(300_000L * 36);
        // 희망저축계좌Ⅱ는 연차별 10만 → 20만 → 30만원
        assertThat(find(res.evaluations(), "hope-savings").supportTotal()).isEqualTo((100_000L + 200_000 + 300_000) * 12);
    }

    @Test
    void 금리만_공시된_청약통장은_금액_없이_혜택만_보여주고_조합에서_빠진다() {
        RecommendResponse res = service.recommend(new UserProfile(29, 4000, EmploymentType.REGULAR, 30, 36));

        Evaluation dream = find(res.evaluations(), "housing-dream");
        assertThat(dream.supportTotal()).isZero();
        assertThat(dream.otherBenefits()).isNotEmpty();
        assertThat(res.bundle().items()).noneSatisfy(e -> assertThat(e.productId()).isEqualTo("housing-dream"));
    }

    @Test
    void 나이가_많으면_청년_상품은_제외된다() {
        RecommendResponse res = service.recommend(new UserProfile(45, 4000, EmploymentType.REGULAR, 30, 24));

        assertThat(res.exclusions()).anySatisfy(x -> assertThat(x.productId()).isEqualTo("youth-future"));
        assertThat(res.evaluations()).noneSatisfy(e -> assertThat(e.productId()).isEqualTo("youth-future"));
    }

    @Test
    void 구직촉진수당은_청년이면_중위소득_120퍼센트까지_대상이다() {
        RecommendResponse youth = service.recommend(new UserProfile(30, 3000, EmploymentType.JOB_SEEKER, 0, 12));
        RecommendResponse older = service.recommend(new UserProfile(40, 3000, EmploymentType.JOB_SEEKER, 0, 12));

        assertThat(youth.evaluations()).anySatisfy(e -> assertThat(e.productId()).isEqualTo("job-seeking"));
        assertThat(older.exclusions()).anySatisfy(x -> assertThat(x.productId()).isEqualTo("job-seeking"));
    }

    private static Evaluation find(List<Evaluation> list, String id) {
        return list.stream().filter(e -> e.productId().equals(id)).findFirst().orElseThrow();
    }
}
