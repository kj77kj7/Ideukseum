package com.capstone.benefit.rag;

import org.springframework.ai.document.Document;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 답변의 근거가 된 안내문 조각. 화면에 "근거: 청년미래적금 · 중도해지"처럼 표시한다. */
public record Source(String productId, String productName, String section, double score) {

    private static final Pattern HEADING = Pattern.compile("(?m)^##\\s*(.+)$");

    public static Source from(Document d) {
        Matcher m = HEADING.matcher(d.getText() == null ? "" : d.getText());
        return new Source(
                String.valueOf(d.getMetadata().get("productId")),
                String.valueOf(d.getMetadata().get("title")),
                m.find() ? m.group(1).trim() : String.valueOf(d.getMetadata().getOrDefault("section", "")),
                d.getScore() == null ? 0 : Math.round(d.getScore() * 100) / 100.0);
    }
}
