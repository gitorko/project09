package com.demo.project09.dto;

/** One long-term fact remembered about a user. */
public record MemoryItem(long id, String fact, String createdAt) {
}
