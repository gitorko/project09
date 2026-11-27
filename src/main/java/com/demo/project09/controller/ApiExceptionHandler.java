package com.demo.project09.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;

import java.util.NoSuchElementException;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(IllegalArgumentException.class)
    public ProblemDetail badRequest(IllegalArgumentException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, e.getMessage());
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ProblemDetail notFound(NoSuchElementException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.NOT_FOUND, e.getMessage());
    }

    @ExceptionHandler({IllegalStateException.class, DuplicateKeyException.class})
    public ProblemDetail conflict(RuntimeException e) {
        String msg = e instanceof DuplicateKeyException ? "Already exists" : e.getMessage();
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, msg);
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ProblemDetail ollamaUnreachable(ResourceAccessException e) {
        log.warn("Cannot reach Ollama: {}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "Cannot reach Ollama. Is it running (ollama serve) at spring.ai.ollama.base-url?");
    }

    @ExceptionHandler({NonTransientAiException.class, TransientAiException.class})
    public ProblemDetail llmError(RuntimeException e) {
        log.warn("Ollama call failed: {}", e.getMessage());
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_GATEWAY,
                "Ollama error (is the model pulled? try: ollama pull llama3.1): " + e.getMessage());
    }
}
