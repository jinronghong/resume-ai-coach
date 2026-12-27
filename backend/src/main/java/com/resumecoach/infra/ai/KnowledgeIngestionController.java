package com.resumecoach.infra.ai;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/knowledge")
public class KnowledgeIngestionController {

    private final KnowledgeIngestionService knowledgeIngestionService;
    private final String adminSecret;

    public KnowledgeIngestionController(KnowledgeIngestionService knowledgeIngestionService,
                                        @Value("${app.admin-secret}") String adminSecret) {
        this.knowledgeIngestionService = knowledgeIngestionService;
        this.adminSecret = adminSecret;
    }

    @PostMapping("/ingest")
    public Result<Map<String, Integer>> ingest(
            @RequestHeader(value = "X-Admin-Secret", required = false) String requestSecret) {
        if (requestSecret == null || adminSecret == null
                || !MessageDigest.isEqual(adminSecret.getBytes(StandardCharsets.UTF_8),
                        requestSecret.getBytes(StandardCharsets.UTF_8))) {
            throw new BizException(403, "管理密钥缺失或错误，禁止灌库操作");
        }
        int count = knowledgeIngestionService.ingest();
        return Result.ok(Map.of("chunkCount", count));
    }
}
