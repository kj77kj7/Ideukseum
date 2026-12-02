package com.capstone.benefit.web;

import com.capstone.benefit.data.OfficialInfo;
import com.capstone.benefit.data.PublicDataService;
import com.capstone.benefit.model.EmploymentType;
import com.capstone.benefit.model.Product;
import com.capstone.benefit.model.RecommendResponse;
import com.capstone.benefit.model.UserProfile;
import com.capstone.benefit.service.ProductCatalog;
import com.capstone.benefit.service.RecommendService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api")
public class ApiController {

    private final RecommendService recommendService;
    private final ProductCatalog catalog;
    private final PublicDataService publicDataService;

    public ApiController(RecommendService recommendService, ProductCatalog catalog, PublicDataService publicDataService) {
        this.recommendService = recommendService;
        this.catalog = catalog;
        this.publicDataService = publicDataService;
    }

    @PostMapping("/recommend")
    public RecommendResponse recommend(@Valid @RequestBody UserProfile profile) {
        return recommendService.recommend(profile);
    }

    @GetMapping("/products")
    public List<Product> products() {
        return catalog.findAll();
    }

    @GetMapping("/employment-types")
    public List<Map<String, String>> employmentTypes() {
        return Arrays.stream(EmploymentType.values())
                .map(t -> Map.of("value", t.name(), "label", t.getLabel()))
                .toList();
    }

    /** 데이터 수집 현황. 서버가 켜질 때 공공 API를 부른 결과 */
    @GetMapping("/meta")
    public Map<String, Object> meta() {
        return Map.of(
                "productCount", catalog.findAll().size(),
                "lastSync", publicDataService.lastSync(),
                "marketRate", catalog.marketRate(),
                "sources", publicDataService.statuses());
    }

    /** 제도 하나의 공식 안내 원문 (상세 패널의 '공식 안내' 링크) */
    @GetMapping("/official/{productId}")
    public Optional<OfficialInfo> official(@PathVariable String productId) {
        return publicDataService.officialInfo(productId);
    }
}
