package com.capstone.benefit.ai;

import com.capstone.benefit.model.UserProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;

import java.util.List;

@RestController
@RequestMapping("/ai")
public class AiController {

    @Autowired
    private ExplainService explainService;

    @Autowired
    private ChecklistService checklistService;

    /** 수업 9/16 story-stream: 계산 결과를 쉬운 말로 스트리밍 설명 */
    @PostMapping("/explain-stream")
    public Flux<String> explainStream(UserProfile profile, String productId, boolean bundle) {
        return explainService.generateStreamText(profile, productId, bundle);
    }

    /** 수업 9/30 listoutput2: 신청 전 체크리스트 */
    @PostMapping("/checklist")
    public List<String> checklist(String productId) {
        return checklistService.listOutput(productId);
    }
}
