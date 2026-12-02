package com.capstone.benefit.chat.tool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 수업(11/25) DateTimeTools. AI는 오늘 날짜를 모르므로
 * "근로장려금 지금 신청할 수 있어요?"처럼 날짜에 따라 답이 달라지는 질문에서 이 도구로 날짜를 확인한다.
 */
@Component
public class DateTimeTools {

    private static final Logger log = LoggerFactory.getLogger(DateTimeTools.class);

    @Tool(description = """
            현재 날짜와 시간 정보를 제공합니다.
            AI는 오늘 날짜를 모르므로 '지금', '오늘', '올해', 신청 기간 · 마감처럼 날짜가 필요한 질문에는
            날짜를 짐작하지 말고 반드시 이 도구를 먼저 호출합니다.""")
    public String getCurrentDateTime() {
        String now = LocalDateTime.now().toString();
        log.info("[tool] getCurrentDateTime → {}", now);
        return now;
    }
}
