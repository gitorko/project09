package com.demo.project09.dto;

import jakarta.validation.constraints.NotBlank;

/** @param name 1-50 chars: lowercase letters, digits, '-' or '_' (input is lower-cased) */
public record CreateSectionRequest(@NotBlank String name, String description) {
}
