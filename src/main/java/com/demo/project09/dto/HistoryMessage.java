package com.demo.project09.dto;

/** @param role user, assistant, or system (a system entry is the summary of older turns) */
public record HistoryMessage(String role, String text) {
}
