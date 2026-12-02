package com.capstone.benefit.chat.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 수업(11/25) DateTimeTools. AI는 오늘 날짜를 모르므로
 * "근로장려금 지금 신청할 수 있어요?"처럼 날짜에 따라 답이 달라지는 질문에서 이 도구로 날짜를 확인한다.
 */
@Component
public class DateTimeTools {

    @Tool(description = "현재 날짜와 시간 정보를 제공합니다.")
    public String getCurrentDateTime() {
        return LocalDateTime.now().toString();
    }
}
