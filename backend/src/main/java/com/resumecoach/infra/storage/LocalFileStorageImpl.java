package com.resumecoach.infra.storage;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Component
public class LocalFileStorageImpl implements FileStorageService {

    private final Path baseDir = Paths.get("./uploads");

    @Override
    public String store(String fileName, byte[] content) {
        try {
            Files.createDirectories(baseDir);
            String storedFileName = UUID.randomUUID() + ".pdf";
            Path target = baseDir.resolve(storedFileName);
            Files.write(target, content);
            return target.toString();
        } catch (IOException e) {
            throw new UncheckedIOException("文件保存失败", e);
        }
    }
}
