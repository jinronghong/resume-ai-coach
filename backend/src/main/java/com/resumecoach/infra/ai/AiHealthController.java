package com.resumecoach.infra.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/health")
@Profile("dev")
public class AiHealthController {

    private final ChatClient deepseekChatClient;
    private final ChatClient qwenChatClient;

    public AiHealthController(@Qualifier("deepseekChatClient") ChatClient deepseekChatClient,
                              @Qualifier("qwenChatClient") ChatClient qwenChatClient) {
        this.deepseekChatClient = deepseekChatClient;
        this.qwenChatClient = qwenChatClient;
    }

    @GetMapping("/ai")
    public ResponseEntity<String> checkAi(@RequestParam(defaultValue = "deepseek") String model) {
        ChatClient chatClient = switch (model.toLowerCase()) {
            case "deepseek" -> deepseekChatClient;
            case "qwen" -> qwenChatClient;
            default -> null;
        };
        if (chatClient == null) {
            return ResponseEntity.badRequest().body("不支持的模型: " + model + "，可选值: deepseek, qwen");
        }
        String reply = chatClient.prompt()
                .user("请简短回复：连接成功")
                .call()
                .content();
        return ResponseEntity.ok(reply);
    }
}
