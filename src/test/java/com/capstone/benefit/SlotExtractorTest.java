package com.capstone.benefit;

import com.capstone.benefit.chat.ProfileDraft;
import com.capstone.benefit.chat.SlotExtractor;
import com.capstone.benefit.model.EmploymentType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SlotExtractorTest {

    final SlotExtractor ex = new SlotExtractor();

    @Test
    void 한_문장에_다섯_가지가_모두_있으면_전부_뽑는다() {
        ProfileDraft d = ex.extract("27살 정규직이고 연봉은 2,800만원이에요. 한 달에 50만원 정도 저축할 수 있고 3년 뒤에 쓸 돈이에요.");
        assertThat(d).isEqualTo(new ProfileDraft(27, 2800, EmploymentType.REGULAR, 50, 36));
    }

    @Test
    void 짧게_말해도_뽑는다() {
        assertThat(ex.extract("연봉 3200이고 월 30만원 저축 가능해요. 2년 뒤에 쓸 거예요"))
                .isEqualTo(new ProfileDraft(null, 3200, null, 30, 24));
        assertThat(ex.extract("연봉 3천, 월 70 모을 수 있어요"))
                .isEqualTo(new ProfileDraft(null, 3000, null, 70, null));
    }

    @Test
    void 일부만_말하면_나머지는_비워_둔다() {
        ProfileDraft d = ex.extract("29살 계약직이에요. 받을 수 있는 혜택 있나요?");
        assertThat(d).isEqualTo(new ProfileDraft(29, null, EmploymentType.CONTRACT, null, null));
        assertThat(d.missing()).containsExactly("연소득", "월 저축여력");
    }

    @Test
    void 쓸_시점을_말하지_않아도_네_가지가_있으면_계산할_수_있다() {
        ProfileDraft d = ex.extract("24살 정규직, 연봉 3300이고 한달에 50만원 이하로 저축하고 싶어요");
        assertThat(d.isComplete()).isTrue();
        assertThat(d.goalMonths()).isNull();
        assertThat(d.toProfile().goalMonths()).isEqualTo(ProfileDraft.GOAL_UNSET);
        assertThat(ex.extract("기간은 상관없어요").goalMonths()).isEqualTo(ProfileDraft.GOAL_UNSET);
        assertThat(ex.extract("내후년에 결혼해요").goalMonths()).isEqualTo(24);
    }

    @Test
    void 소득_없음과_월급과_미정을_해석한다() {
        assertThat(ex.extract("24살 구직 중이라 소득은 없어요. 월 10만원 정도는 모을 수 있고 1년 안에 쓸 것 같아요"))
                .isEqualTo(new ProfileDraft(24, 0, EmploymentType.JOB_SEEKER, 10, 12));
        assertThat(ex.extract("월급 250 받아요").annualIncome()).isEqualTo(3000);
        assertThat(ex.extract("쓸 시점은 아직 정하지 않았어요").goalMonths()).isEqualTo(120);
        assertThat(ex.extract("월세 50 내고 있어요").monthlySaving()).isNull();
        assertThat(ex.extract("20대 후반 프리랜서예요").age()).isEqualTo(28);
        assertThat(ex.extract("30대 초반이에요").age()).isEqualTo(32);
    }

    @Test
    void 조건_없는_질문에서는_아무것도_뽑지_않는다() {
        assertThat(ex.extract("청년미래적금이랑 청년내일저축계좌 같이 가입할 수 있어요?").isEmpty()).isTrue();
    }
}
