package com.capstone.benefit.rag;

import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@RestController
@RequestMapping("/rag")
public class RagController {

    @Autowired
    private RagService ragService;

    /** 수업 11/18: 안내문 파일(.txt · .md)을 올려 추출-변환-적재. productId를 주면 그 제도 문서로 검색된다 */
    @PostMapping("/etl")
    public String etl(MultipartFile file, String productId) throws IOException {
        return ragService.etl(file, productId);
    }

    /** 수업 10/07 search2: 질문과 가까운 안내문 조각과 유사도를 확인 */
    @PostMapping("/search")
    public List<Hit> search(String question, String productId) {
        List<String> filter = productId == null || productId.isBlank() ? List.of() : List.of(productId);
        List<Document> documentlist = ragService.search(question, filter);
        List<Hit> result = new ArrayList<>();
        for (Document document : documentlist) {
            result.add(new Hit(document.getText(), document.getScore(), document.getMetadata().get("productId")));
        }
        return result;
    }
}
