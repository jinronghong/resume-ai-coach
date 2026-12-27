package com.resumecoach.infra.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

@Service
public class ResilientChatService {

    private static final Logger log = LoggerFactory.getLogger(ResilientChatService.class);
    private static final Duration CHUNK_TIMEOUT = Duration.ofSeconds(15);
    public static final String DEEPSEEK_MODEL_NAME = "deepseek-chat";
    public static final String QWEN_MODEL_NAME = "qwen-plus";

    private final ChatClient deepseekChatClient;
    private final ChatClient qwenChatClient;

    public ResilientChatService(@Qualifier("deepseekChatClient") ChatClient deepseekChatClient,
                                @Qualifier("qwenChatClient") ChatClient qwenChatClient) {
        this.deepseekChatClient = deepseekChatClient;
        this.qwenChatClient = qwenChatClient;
    }

    public Flux<String> streamWithFallback(String systemPrompt, String userPrompt) {
        return streamWithFallback(systemPrompt, userPrompt, model -> { });
    }

    public Flux<String> streamWithFallback(String systemPrompt, String userPrompt, Consumer<String> onModelUsed) {
        AtomicBoolean hasEmitted = new AtomicBoolean(false);
        onModelUsed.accept(DEEPSEEK_MODEL_NAME);
        return buildStream(deepseekChatClient, systemPrompt, userPrompt, hasEmitted)
                .onErrorResume(ex -> {
                    if (!hasEmitted.get()) {
                        log.warn("主模型 DeepSeek 首字输出前异常，自动降级至备用模型 Qwen: {}", ex.getMessage());
                        onModelUsed.accept(QWEN_MODEL_NAME);
                        return buildStream(qwenChatClient, systemPrompt, userPrompt, hasEmitted);
                    }
                    // 已向客户端输出部分内容后断连，直接抛错走退款/失败补偿，不拼接两个模型的半截输出
                    log.error("主模型流式中途断连（已输出内容），不执行降级拼接: {}", ex.getMessage());
                    return Flux.error(ex);
                });
    }

    public String callWithFallback(String systemPrompt, String userPrompt) {
        try {
            return deepseekChatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .call()
                    .content();
        } catch (Exception ex) {
            log.warn("同步调用主模型 DeepSeek 异常，自动降级至备用模型 Qwen: {}", ex.getMessage());
            return qwenChatClient.prompt()
                    .system(systemPrompt)
                    .user(userPrompt)
                    .call()
                    .content();
        }
    }

    private Flux<String> buildStream(ChatClient chatClient, String systemPrompt, String userPrompt, AtomicBoolean hasEmitted) {
        return chatClient.prompt()
                .system(systemPrompt)
                .user(userPrompt)
                .stream()
                .content()
                .timeout(CHUNK_TIMEOUT)
                // 过滤 OpenAI 协议首包空字符串等无效分片，避免误判已吐字导致无法降级
                .filter(Objects::nonNull)
                .filter(chunk -> !chunk.isEmpty())
                .doOnNext(chunk -> hasEmitted.set(true));
    }
}
