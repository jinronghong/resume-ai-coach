package com.resumecoach.modules.resume.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.resumecoach.common.BizException;
import com.resumecoach.common.HashUtil;
import com.resumecoach.infra.ai.AiProviderProperties;
import com.resumecoach.infra.storage.FileStorageService;
import com.resumecoach.modules.resume.dto.ResumeDetailResponse;
import com.resumecoach.modules.resume.dto.ResumeListItemResponse;
import com.resumecoach.modules.resume.entity.ResumeDocument;
import com.resumecoach.modules.resume.mapper.ResumeMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.plugins.jpeg.JPEGImageWriteParam;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

@Service
public class ResumeService {

    private static final Logger log = LoggerFactory.getLogger(ResumeService.class);

    private static final long MAX_FILE_SIZE_BYTES = 5L * 1024 * 1024;
    private static final int MAX_PAGES = 5;
    private static final String OCR_SYSTEM_PROMPT = "逐字准确提取简历全部文本与数字（含邮箱、手机号、日期、压测指标），保持阅读顺序，不要遗漏或改写任何内容，直接输出纯文本";

    private final ResumeMapper resumeMapper;
    private final FileStorageService fileStorageService;
    private final ResumeParseService resumeParseService;
    private final ObjectMapper objectMapper;
    private final RestClient qwenRestClient;
    private final String qwenBaseUrl;
    private final String vlModel;

    public ResumeService(ResumeMapper resumeMapper,
                         FileStorageService fileStorageService,
                         ResumeParseService resumeParseService,
                         ObjectMapper objectMapper,
                         AiProviderProperties aiProviderProperties,
                         @Value("${ai.providers.qwen.vl-model:qwen3-vl-plus}") String vlModel) {
        this.resumeMapper = resumeMapper;
        this.fileStorageService = fileStorageService;
        this.resumeParseService = resumeParseService;
        this.objectMapper = objectMapper;
        this.vlModel = vlModel;

        AiProviderProperties.Provider qwen = aiProviderProperties.getProviders().get("qwen");
        this.qwenBaseUrl = qwen.getBaseUrl();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(10));
        requestFactory.setReadTimeout(Duration.ofSeconds(120));
        this.qwenRestClient = RestClient.builder()
                .baseUrl(qwen.getBaseUrl())
                .defaultHeader("Authorization", "Bearer " + qwen.getApiKey())
                .requestFactory(requestFactory)
                .build();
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

        String fileHash = HashUtil.sha256Hex(bytes);
        ResumeDocument existing = resumeMapper.findSuccessByUserIdAndHash(userId, fileHash);
        if (existing != null) {
            return toDetailResponse(existing);
        }

        String rawText = extractPdfText(bytes);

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

    public ResumeDetailResponse getActiveDetail(Long userId, Long resumeId) {
        ResumeDocument document = resumeMapper.findActiveByIdAndUserId(resumeId, userId);
        if (document == null) {
            throw new BizException(404, "该简历不存在或已被删除，请重新选择有效简历");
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

            String raw = "";
            try {
                raw = stripper.getText(document);
            } catch (IOException e) {
                log.warn("PDFBox 常规文本提取异常，将尝试视觉 OCR 兜底: {}", e.getMessage());
            }

            int brokenCount = 0;
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == '\u0000' || c == '\uFFFD') {
                    brokenCount++;
                }
            }
            int validLen = raw.replaceAll("\\s+", "").length();
            if (brokenCount <= 5 && validLen >= 50) {
                // PostgreSQL TEXT/JSONB 不允许 0x00 字节，同时剔除 PDF 提取出的其他多余控制字符（保留换行和制表符）
                return cleanControlChars(raw);
            }

            log.warn("PDF 常规文本质量不达标（brokenCount={}, validLen={}），降级调用 Qwen-VL 视觉 OCR", brokenCount, validLen);
            return extractByVisionOcr(document);
        } catch (BizException e) {
            throw e;
        } catch (IOException e) {
            throw new BizException("PDF 文件损坏或无法解析");
        }
    }

    private String extractByVisionOcr(PDDocument document) {
        try {
            PDFRenderer renderer = new PDFRenderer(document);
            List<Map<String, Object>> imageContents = new ArrayList<>();
            for (int pageIndex = 0; pageIndex < document.getNumberOfPages(); pageIndex++) {
                BufferedImage image = renderer.renderImageWithDPI(pageIndex, 150, ImageType.RGB);
                String base64 = encodeJpegBase64(image);
                imageContents.add(Map.of(
                        "type", "image_url",
                        "image_url", Map.of("url", "data:image/jpeg;base64," + base64)
                ));
            }

            imageContents.add(Map.of("type", "text", "text", OCR_SYSTEM_PROMPT));
            Map<String, Object> payload = Map.of(
                    "model", vlModel,
                    "messages", List.of(
                            Map.of("role", "user", "content", imageContents)
                    )
            );
            String chatCompletionsUrl = qwenBaseUrl.replaceAll("/+$", "") + "/v1/chat/completions";
            JsonNode response = qwenRestClient.post()
                    .uri(chatCompletionsUrl)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);

            String ocrText = response == null ? "" : response.path("choices").path(0).path("message").path("content").asText("");
            if (ocrText.isBlank()) {
                log.error("Qwen-VL 视觉 OCR 返回内容为空");
                throw new BizException("简历文字识别结果为空，请确认 PDF 内容清晰后重新上传");
            }
            return cleanControlChars(ocrText);
        } catch (BizException e) {
            throw e;
        } catch (RestClientResponseException e) {
            log.error("Qwen-VL 视觉 OCR 上游返回错误, statusCode={}, body={}", e.getStatusCode(), e.getResponseBodyAsString());
            throw new BizException("简历文字识别失败：视觉 OCR 服务返回异常（" + e.getStatusCode().value() + "），请稍后重试或用 Word/WPS 重新导出标准 PDF");
        } catch (Exception e) {
            log.error("Qwen-VL 视觉 OCR 调用失败", e);
            throw new BizException("简历文字识别失败：视觉 OCR 服务暂不可用，请稍后重试或用 Word/WPS 重新导出标准 PDF");
        }
    }

    private String encodeJpegBase64(BufferedImage image) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
        if (!writers.hasNext()) {
            throw new IOException("当前环境不支持 JPEG 编码");
        }
        ImageWriter writer = writers.next();
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            JPEGImageWriteParam param = new JPEGImageWriteParam(null);
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.85f);
            try (ImageOutputStream ios = ImageIO.createImageOutputStream(baos)) {
                writer.setOutput(ios);
                writer.write(null, new IIOImage(image, null, null), param);
            } finally {
                writer.dispose();
            }
            return Base64.getEncoder().encodeToString(baos.toByteArray());
        }
    }

    private String cleanControlChars(String text) {
        return text.replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]", "");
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
