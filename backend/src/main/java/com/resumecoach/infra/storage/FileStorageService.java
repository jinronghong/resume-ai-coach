package com.resumecoach.infra.storage;

public interface FileStorageService {

    String store(String fileName, byte[] content);
}
