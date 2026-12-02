package com.capstone.benefit.data;

/**
 * 공공 API에서 받은 제도 공식 안내 한 건.
 * 계산 수치는 ProductCatalog에 정리해 두고, 이 원문은 화면의 '공식 안내' 링크와 RAG 근거 문서로 쓴다.
 * 바뀌기 전 제도의 안내(예: 청년미래적금 이전의 청년도약계좌)도 같은 형태로 받아 '변경 전 정보'로 적재한다.
 */
public record OfficialInfo(
        String productId,
        String source,      // 어느 API에서 받았는지 (예: 행정안전부 공공서비스(혜택) 정보)
        String serviceId,   // 기관의 서비스 ID
        String name,
        String org,
        String summary,
        String target,      // 지원 대상 · 선정 기준
        String content,     // 지원 내용
        String applyPeriod,
        String url,
        String updatedAt) {

    /** RAG에 넣을 안내문 형태. 수업 ETL의 TextReader가 읽을 수 있게 글로 만든다 */
    public String toDocument() {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(name).append(" 공식 안내\n\n");
        sb.append("## 공식 안내 (").append(source);
        if (updatedAt != null && !updatedAt.isBlank()) {
            sb.append(" · ").append(updatedAt).append(updatedAt.endsWith("기준") ? "" : " 수정");
        }
        sb.append(")\n");
        append(sb, "소관 기관", org);
        append(sb, "요약", summary);
        append(sb, "지원 대상", target);
        append(sb, "지원 내용", content);
        append(sb, "신청 기간", applyPeriod);
        append(sb, "상세 안내", url);
        return sb.toString();
    }

    /** 변경 전 정보: 지금 기준이 아닐 수 있다는 점을 문서 첫머리에 적어 둔다 */
    public String toPreviousDocument() {
        StringBuilder sb = new StringBuilder();
        sb.append("# ").append(name).append(" 변경 전 정보\n\n");
        sb.append("## 변경 전 정보 (").append(source);
        if (updatedAt != null && !updatedAt.isBlank()) {
            sb.append(" · ").append(updatedAt).append(" 수정");
        }
        sb.append(")\n");
        sb.append("주의: 제도가 바뀌기 전의 안내라 지금 기준과 다를 수 있다. 현재 공식 안내가 없을 때만 참고한다.\n");
        append(sb, "소관 기관", org);
        append(sb, "요약", summary);
        append(sb, "지원 대상", target);
        append(sb, "지원 내용", content);
        append(sb, "신청 기간", applyPeriod);
        append(sb, "상세 안내", url);
        return sb.toString();
    }

    private static void append(StringBuilder sb, String label, String value) {
        if (value != null && !value.isBlank()) {
            sb.append(label).append(": ").append(value.strip()).append("\n");
        }
    }
}
