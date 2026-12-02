package com.capstone.benefit.faq;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 수업 FaceAuthControl의 signup · login을 자주 묻는 질문에 맞게 옮겼다 */
@RestController
@RequestMapping("/faq")
@Profile("!memory")
public class FaqController {

    @Autowired
    FaqService faqService;

    /** 예시 질문 등록 (signup) */
    @PostMapping("/add")
    public String add(String question, String intent) {
        return faqService.add(question, intent);
    }

    /** 가장 가까운 예시 질문과 거리 (login) */
    @PostMapping("/find")
    public FaqService.Match find(String question) {
        return faqService.nearest(question);
    }
}
