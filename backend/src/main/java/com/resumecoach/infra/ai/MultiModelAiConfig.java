package com.resumecoach.infra.ai;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(AiProviderProperties.class)
public class MultiModelAiConfig {

    @Bean("deepseekChatClient")
    public ChatClient deepseekChatClient(AiProviderProperties properties) {
        return buildChatClient(properties.getProviders().get("deepseek"));
    }

    @Bean("qwenChatClient")
    public ChatClient qwenChatClient(AiProviderProperties properties) {
        return buildChatClient(properties.getProviders().get("qwen"));
    }

    private ChatClient buildChatClient(AiProviderProperties.Provider provider) {
        OpenAiApi openAiApi = OpenAiApi.builder()
                .baseUrl(provider.getBaseUrl())
                .apiKey(provider.getApiKey())
                .build();

        OpenAiChatModel chatModel = OpenAiChatModel.builder()
                .openAiApi(openAiApi)
                .defaultOptions(OpenAiChatOptions.builder()
                        .model(provider.getModel())
                        .temperature(provider.getTemperature())
                        .build())
                .build();

        return ChatClient.builder(chatModel).build();
    }
}
