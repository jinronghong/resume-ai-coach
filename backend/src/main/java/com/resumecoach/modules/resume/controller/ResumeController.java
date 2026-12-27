package com.resumecoach.modules.resume.controller;

import com.resumecoach.common.BizException;
import com.resumecoach.common.Result;
import com.resumecoach.common.UserContext;
import com.resumecoach.modules.resume.dto.ResumeDetailResponse;
import com.resumecoach.modules.resume.dto.ResumeListItemResponse;
import com.resumecoach.modules.resume.service.ResumeService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/resumes")
public class ResumeController {

    private final ResumeService resumeService;

    public ResumeController(ResumeService resumeService) {
        this.resumeService = resumeService;
    }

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

    private Long currentUserId() {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BizException(401, "未登录");
        }
        return userId;
    }
}
