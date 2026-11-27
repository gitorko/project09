package com.demo.project09.dto;

import jakarta.validation.constraints.NotBlank;

public record UrlRequest(@NotBlank String url) {
}
