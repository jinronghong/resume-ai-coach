package com.resumecoach.modules.resume.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.resumecoach.common.BizException;
import com.resumecoach.common.HashUtil;
import com.resumecoach.infra.storage.FileStorageService;
import com.resumecoach.modules.resume.dto.ResumeDetailResponse;
import com.resumecoach.modules.resume.dto.ResumeListItemResponse;
import com.resumecoach.modules.resume.entity.ResumeDocument;
import com.resumecoach.modules.resume.mapper.ResumeMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class ResumeService {

    private static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_PAGES = 5;

    private final ResumeMapper resumeMapper;
    private final FileStorageService fileStorageService;
    private final ResumeParseService resumeParseService;
    private final ObjectMapper objectMapper;

    public ResumeService(ResumeMapper resumeMapper,
                         FileStorageService fileStorageService,
                         ResumeParseService resumeParseService,
                         ObjectMapper objectMapper) {
        this.resumeMapper = resumeMapper;
        this.fileStorageService = fileStorageService;
        this.resumeParseService = resumeParseService;
        this.objectMapper = objectMapper;
    }

    public ResumeDetailResponse upload(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BizException("上传文件不能为空");
        }
        if (file.getSize() > MAX_FILE_SIZE_BYTES) {
            throw new BizException("PDF 文件大小不能超过 5MB");
        }
        String originalFilename = file.getOriginalFilename();
        if (originalFilename == null || !originalFilename.toLowerCase().endsWith(".pdf")) {
            throw new BizException("仅支持上传 PDF 格式文件");
        }
        String contentType = file.getContentType();
        if (contentType != null && !contentType.equalsIgnoreCase("application/pdf")
                && !contentType.equalsIgnoreCase("application/octet-stream")) {
            throw new BizException("文件类型必须是 PDF");
        }

        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BizException("文件读取失败");
        }

        String rawText = extractPdfText(bytes);
        String fileHash = HashUtil.sha256Hex(bytes);

        ResumeDocument existing = resumeMapper.findSuccessByUserIdAndHash(userId, fileHash);
        if (existing != null) {
            return toDetailResponse(existing);
        }

        String storagePath;
        try {
            storagePath = fileStorageService.store(originalFilename, bytes);
        } catch (UncheckedIOException e) {
            throw new BizException(500, "文件保存失败");
        }

        ResumeDocument document = new ResumeDocument();
        document.setUserId(userId);
        document.setFileName(originalFilename.length() > 255 ? originalFilename.substring(0, 255) : originalFilename);
        document.setFileHash(fileHash);
        document.setOssUrl(storagePath);
        document.setParseStatus("PENDING");
        document.setRawText(rawText);
        resumeMapper.insert(document);

        resumeParseService.parseAsync(document.getId(), userId, rawText);
        return toDetailResponse(document);
    }

    public ResumeDetailResponse getDetail(Long userId, Long resumeId) {
        ResumeDocument document = resumeMapper.findByIdAndUserId(resumeId, userId);
        if (document == null) {
            throw new BizException(404, "简历不存在");
        }
        return toDetailResponse(document);
    }

    public List<ResumeListItemResponse> list(Long userId) {
        return resumeMapper.findByUserId(userId).stream()
                .map(doc -> new ResumeListItemResponse(doc.getId(), doc.getFileName(), doc.getParseStatus(), doc.getCreatedAt()))
                .toList();
    }

    public void softDelete(Long userId, Long id) {
        int updated = resumeMapper.softDelete(id, userId);
        if (updated != 1) {
            throw new BizException(404, "简历不存在或已删除");
        }
    }

    public Map<Long, String> getFileNameMap(Long userId) {
        Map<Long, String> names = new HashMap<>();
        for (ResumeDocument doc : resumeMapper.findFileNamesByUserId(userId)) {
            names.put(doc.getId(), doc.getFileName());
        }
        return names;
    }

    public ResumePdfFile getPdfFile(Long userId, Long resumeId) {
        ResumeDocument doc = resumeMapper.findByIdAndUserId(resumeId, userId);
        if (doc == null) {
            throw new BizException(404, "简历不存在");
        }
        try {
            byte[] bytes = Files.readAllBytes(Paths.get(doc.getOssUrl()));
            return new ResumePdfFile(doc.getFileName(), bytes);
        } catch (IOException | RuntimeException e) {
            throw new BizException(404, "原始 PDF 文件不存在或已被清理");
        }
    }

    public record ResumePdfFile(String fileName, byte[] bytes) {
    }

    private String extractPdfText(byte[] bytes) {
        try (PDDocument document = Loader.loadPDF(bytes)) {
            if (document.getNumberOfPages() > MAX_PAGES) {
                throw new BizException("PDF 页数不能超过 5 页");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            String raw = stripper.getText(document);

            int brokenCharCount = 0;
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == '\u0000' || c == '\uFFFD') {
                    brokenCharCount++;
                }
            }
            if (brokenCharCount > 5) {
                throw new BizException("检测到该 PDF 存在字体编码损坏（可能导致数字或文字缺失），请用 Word/WPS 或浏览器打印为标准 PDF 后重新上传");
            }

            // PostgreSQL TEXT/JSONB 不允许 0x00 字节，同时剔除 PDF 提取出的其他多余控制字符（保留换行和制表符）
            return raw.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]", "");
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException("PDF 文件损坏或无法解析");
        }
    }

    private ResumeDetailResponse toDetailResponse(ResumeDocument doc) {
        JsonNode structuredJson = null;
        if (doc.getStructuredJson() != null && !doc.getStructuredJson().isBlank()) {
            try {
                structuredJson = objectMapper.readTree(doc.getStructuredJson());
            } catch (JsonProcessingException ignored) {
                // 非预期脏数据时不阻塞状态返回
            }
        }
        return new ResumeDetailResponse(doc.getId(), doc.getFileName(), doc.getParseStatus(), structuredJson, doc.getRawText(), doc.getCreatedAt());
    }
}
