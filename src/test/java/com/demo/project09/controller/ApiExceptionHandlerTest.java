package com.demo.project09.controller;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.ResourceAccessException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ApiExceptionHandlerTest {

    @RestController
    static class Boom {
        @GetMapping("/ollama-down")
        String down() {
            throw new ResourceAccessException("Connection refused");
        }

        @GetMapping("/model-missing")
        String missing() {
            throw new NonTransientAiException("model 'llama3.1' not found");
        }

        @GetMapping("/transient")
        String transientError() {
            throw new TransientAiException("overloaded");
        }
    }

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Boom()).setControllerAdvice(new ApiExceptionHandler()).build();
    }

    @Test
    void ollamaDownIs503() throws Exception {
        mvc.perform(get("/ollama-down")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("Ollama")));
    }

    @Test
    void aiErrorsAre502() throws Exception {
        mvc.perform(get("/model-missing")).andExpect(status().isBadGateway());
        mvc.perform(get("/transient")).andExpect(status().isBadGateway());
    }
}
