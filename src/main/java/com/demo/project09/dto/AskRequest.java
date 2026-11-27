package com.demo.project09.dto;

import jakarta.validation.constraints.NotBlank;

import java.util.List;

/**
 * @param section     required; the section (group of PDFs) to answer from
 * @param documentIds optional; narrow the search to these documents within the section
 */
public record AskRequest(@NotBlank(message = "section must not be blank") String section,
                         @NotBlank(message = "question must not be blank") String question,
                         List<String> documentIds) {
}
