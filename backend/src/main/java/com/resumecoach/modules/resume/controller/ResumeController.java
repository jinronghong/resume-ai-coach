package com.resumecoach.modules.resume.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.infra.ratelimit.LimitType;
import com.resumecoach.infra.ratelimit.RateLimit;
import com.resumecoach.modules.resume.dto.ResumeDetailResponse;
import com.resumecoach.modules.resume.dto.ResumeListItemResponse;
import com.resumecoach.modules.resume.service.ResumeService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {

    private final ResumeService resumeService;

    public ResumeController(ResumeService resumeService) {
        this.resumeService = resumeService;
    }

    @RateLimit(type = LimitType.USER_ID, limit = 10, windowSeconds = 60)
    @PostMapping("/upload")
    public Result<ResumeDetailResponse> upload(@RequestParam("file") MultipartFile file) {
        return Result.ok(resumeService.upload(currentUserId(), file));
    }

    @GetMapping("/{id}")
    public Result<ResumeDetailResponse> detail(@PathVariable Long id) {
        return Result.ok(resumeService.getDetail(currentUserId(), id));
    }

    @GetMapping
    public Result<List<ResumeListItemResponse>> list() {
        return Result.ok(resumeService.list(currentUserId()));
    }

    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        resumeService.softDelete(currentUserId(), id);
        return Result.ok(null);
    }

    @GetMapping(value = "/{id}/file", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> file(@PathVariable Long id) {
        ResumeService.ResumePdfFile pdf = resumeService.getPdfFile(currentUserId(), id);
        String encodedName = URLEncoder.encode(pdf.fileName(), StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + encodedName)
                .body(pdf.bytes());
    }

    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return userId;
    }
}
