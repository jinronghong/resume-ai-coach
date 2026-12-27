package com.resumecoach.modules.resume.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.resumecoach.modules.resume.mapper.ResumeMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

@Service
public class ResumeParseService {

    private static final Logger log = LoggerFactory.getLogger(ResumeParseService.class);

    private final ChatClient deepseekChatClient;
    private final ResumeMapper resumeMapper;
    private final ObjectMapper objectMapper;
    private final String promptTemplate;

    public ResumeParseService(@Qualifier("deepseekChatClient") ChatClient deepseekChatClient,
                              ResumeMapper resumeMapper,
                              ObjectMapper objectMapper) throws IOException {
        this.deepseekChatClient = deepseekChatClient;
        this.resumeMapper = resumeMapper;
        this.objectMapper = objectMapper;
        this.promptTemplate = new ClassPathResource("prompts/resume_extract_v1.st")
                .getContentAsString(StandardCharsets.UTF_8);
    }

    @Async("resumeParseExecutor")
    public void parseAsync(Long resumeId, Long userId, String rawText) {
        try {
            resumeMapper.updateStatus(resumeId, userId, "PARSING");
            String content = deepseekChatClient.prompt()
                    .system(promptTemplate)
                    .user(rawText == null || rawText.isBlank() ? "（简历未提取到文字内容）" : rawText)
                    .call()
                    .content();

            String json = stripCodeFence(content);
            JsonNode jsonNode = objectMapper.readTree(json);
            if (jsonNode == null || !jsonNode.isObject()) {
                throw new IllegalStateException("模型返回内容不是合法 JSON 对象");
            }
            resumeMapper.updateSuccess(resumeId, userId, objectMapper.writeValueAsString(jsonNode));
        } catch (Exception e) {
            log.error("简历结构化解析失败, resumeId={}", resumeId, e);
            try {
                resumeMapper.updateStatus(resumeId, userId, "FAILED");
            } catch (Exception updateEx) {
                log.error("更新简历解析失败状态异常, resumeId={}", resumeId, updateEx);
            }
        }
    }

    private String stripCodeFence(String content) {
        if (content == null) {
            return "";
        }
        String text = content.trim();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                text = text.substring(firstNewline + 1, lastFence).trim();
            }
        }
        return text;
    }
}
