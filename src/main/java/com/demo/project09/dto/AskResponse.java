package com.demo.project09.dto;

import java.util.List;

/**
 * @param answered false when the question is not covered by the PDF (answer is a fixed refusal message)
 */
public record AskResponse(String answer, boolean answered, List<Source> sources) {
}
