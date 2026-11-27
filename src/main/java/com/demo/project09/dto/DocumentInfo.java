package com.demo.project09.dto;

/** status: QUEUED, DOWNLOADING, READING, PARSING, EMBEDDING, DONE, FAILED */
public record DocumentInfo(String id, String section, String name, long sizeBytes, String status, int pages,
                           int chunksTotal, int chunksStored, String message, String createdAt) {
}
