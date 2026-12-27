package com.resumecoach.infra.ai;

import com.resumecoach.common.Result;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/knowledge")
public class KnowledgeIngestionController {

    private final KnowledgeIngestionService knowledgeIngestionService;

    public KnowledgeIngestionController(KnowledgeIngestionService knowledgeIngestionService) {
        this.knowledgeIngestionService = knowledgeIngestionService;
    }

    @PostMapping("/ingest")
    public Result<Map<String, Integer>> ingest() {
        int count = knowledgeIngestionService.ingest();
        return Result.ok(Map.of("chunkCount", count));
    }
}
