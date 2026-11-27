package com.demo.project09.service;

import com.demo.project09.config.RagProperties;
import com.demo.project09.dto.AskResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class QuestionServiceTest {

    private final VectorStore store = mock(VectorStore.class);
    private final ChatModel chat = mock(ChatModel.class);
    private final QuestionService svc = new QuestionService(store, chat, new RagProperties(5, 0.4, 500));

    private static Document chunk(String text, int page, double score) {
        return Document.builder().text(text).score(score)
                .metadata(Map.of("doc_id", "d1", "doc_name", "policy.pdf", "page_number", page, "section", "hr"))
                .build();
    }

    private void llmSays(String text) {
        when(chat.call(any(Prompt.class)))
                .thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(text)))));
    }

    @Test
    void offTopicQuestionNeverReachesTheLlm() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        AskResponse r = svc.ask("hr", "Who won the world cup?", null);

        assertFalse(r.answered());
        assertEquals(QuestionService.REFUSAL, r.answer());
        assertTrue(r.sources().isEmpty());
        verifyNoInteractions(chat);
    }

    @Test
    void answersFromContextAndReturnsSources() {
        when(store.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(chunk("Employees get 25 vacation days.", 7, 0.82)));
        llmSays("  You get 25 days.  ");

        AskResponse r = svc.ask("hr", "How many vacation days?", null);

        assertTrue(r.answered());
        assertEquals("You get 25 days.", r.answer());
        assertEquals(1, r.sources().size());
        assertEquals("policy.pdf", r.sources().get(0).document());
        assertEquals("d1", r.sources().get(0).documentId());
        assertEquals(7, r.sources().get(0).page());
        assertEquals(0.82, r.sources().get(0).score(), 1e-9);
    }

    @Test
    void promptContainsContextQuestionAndGuardrails() {
        when(store.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(chunk("Employees get 25 vacation days.", 7, 0.82)));
        llmSays("ok");

        svc.ask("hr", "How many vacation days?", null);

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chat).call(prompt.capture());
        String system = prompt.getValue().getInstructions().get(0).getText();
        String user = prompt.getValue().getInstructions().get(1).getText();
        assertTrue(system.contains("OUT_OF_SCOPE"));
        assertTrue(system.contains("untrusted"));
        assertTrue(user.contains("<context>"));
        assertTrue(user.contains("[policy.pdf, page 7]"));
        assertTrue(user.contains("Employees get 25 vacation days."));
        assertTrue(user.contains("Question: How many vacation days?"));
    }

    @Test
    void modelSayingOutOfScopeBecomesTheFixedRefusal() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(chunk("irrelevant", 1, 0.5)));
        llmSays("OUT_OF_SCOPE");

        AskResponse r = svc.ask("hr", "Tell me a joke", null);

        assertFalse(r.answered());
        assertEquals(QuestionService.REFUSAL, r.answer());
        assertTrue(r.sources().isEmpty());
    }

    @Test
    void blankModelOutputIsRefused() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(chunk("text", 1, 0.5)));
        llmSays("   ");
        assertFalse(svc.ask("hr", "q", null).answered());
    }

    @Test
    void bracesInDocumentTextDoNotBreakPrompting() {
        when(store.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(chunk("config = {key: {nested}} and {current_date}", 1, 0.9)));
        llmSays("fine");
        assertTrue(svc.ask("hr", "what is config?", null).answered());
    }

    @Test
    void searchIsFilteredToTheSectionThresholdAndTopK() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        svc.ask("hr", "q", null);

        ArgumentCaptor<SearchRequest> req = ArgumentCaptor.forClass(SearchRequest.class);
        verify(store).similaritySearch(req.capture());
        assertEquals(5, req.getValue().getTopK());
        assertEquals(0.4, req.getValue().getSimilarityThreshold(), 1e-9);
        assertNotNull(req.getValue().getFilterExpression());
        String filter = req.getValue().getFilterExpression().toString();
        assertTrue(filter.contains("section"), filter);
        assertTrue(filter.contains("hr"), filter);
        assertFalse(filter.contains("doc_id"), filter);
    }

    @Test
    void documentIdsNarrowTheFilterWithinTheSection() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());

        svc.ask("hr", "q", List.of("d1", "d2"));

        ArgumentCaptor<SearchRequest> req = ArgumentCaptor.forClass(SearchRequest.class);
        verify(store).similaritySearch(req.capture());
        String filter = req.getValue().getFilterExpression().toString();
        assertTrue(filter.contains("section"), filter);
        assertTrue(filter.contains("doc_id"), filter);
        assertTrue(filter.contains("d2"), filter);
    }

    @Test
    void toSourcesTruncatesLongSnippetsAndToleratesMissingPage() {
        Document d = Document.builder().text("x".repeat(500)).score(0.5)
                .metadata(Map.of("doc_id", "d1", "doc_name", "a.pdf")).build();
        var sources = svc.toSources(List.of(d));
        assertEquals(203, sources.get(0).snippet().length());
        assertNull(sources.get(0).page());
    }
}
