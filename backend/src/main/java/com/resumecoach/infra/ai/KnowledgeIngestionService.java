package com.resumecoach.infra.ai;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class KnowledgeIngestionService {

    private static final int BATCH_SIZE = 10;

    private final VectorStore vectorStore;
    private final TokenTextSplitter tokenTextSplitter = new TokenTextSplitter(400, 100, 5, 1000, true);
    private final ResourcePatternResolver resourceResolver = new PathMatchingResourcePatternResolver();

    public KnowledgeIngestionService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    public int ingest() {
        Map<String, Document> dedupById = new LinkedHashMap<>();
        try {
            Resource[] resources = resourceResolver.getResources("classpath*:knowledge/*.md");
            for (Resource resource : resources) {
                String fileName = resource.getFilename();
                if (fileName == null || !fileName.endsWith(".md")) {
                    continue;
                }
                String category = fileName.substring(0, fileName.length() - ".md".length());
                String markdown = resource.getContentAsString(StandardCharsets.UTF_8);

                for (String section : splitByH2(markdown)) {
                    List<Document> fineChunks = tokenTextSplitter.split(new Document(section));
                    for (Document chunk : fineChunks) {
                        String content = chunk.getText();
                        if (content == null || content.isBlank()) {
                            continue;
                        }
                        String id = UUID.nameUUIDFromBytes((category + ":" + content).getBytes(StandardCharsets.UTF_8)).toString();
                        Document document = Document.builder()
                                .id(id)
                                .text(content)
                                .metadata("category", category)
                                .metadata("source", fileName)
                                .build();
                        dedupById.put(id, document);
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("读取知识库 Markdown 文件失败", e);
        }

        List<Document> documents = new ArrayList<>(dedupById.values());
        for (int from = 0; from < documents.size(); from += BATCH_SIZE) {
            int to = Math.min(from + BATCH_SIZE, documents.size());
            vectorStore.add(documents.subList(from, to));
        }
        return documents.size();
    }

    private List<String> splitByH2(String markdown) {
        List<String> sections = new ArrayList<>();
        StringBuilder current = null;
        for (String line : markdown.split("\r?\n")) {
            if (line.startsWith("## ")) {
                if (current != null && !current.toString().isBlank()) {
                    sections.add(current.toString().trim());
                }
                current = new StringBuilder();
            }
            if (current != null) {
                current.append(line).append('\n');
            }
        }
        if (current != null && !current.toString().isBlank()) {
            sections.add(current.toString().trim());
        }
        return sections;
    }
}
