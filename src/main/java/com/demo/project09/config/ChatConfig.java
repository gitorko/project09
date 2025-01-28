package com.demo.project09.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.client.advisor.QuestionAnswerAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.InMemoryChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ChatConfig {

    @Bean
    ChatClient chatClient(ChatModel chatModel) {
        return ChatClient.create(chatModel);
    }

    @Bean
    ChatClient agentClient(ChatModel chatModel, VectorStore vectorStore, ChatMemory chatMemory) {
        ChatClient.Builder builder = ChatClient.builder(chatModel);
        return builder.defaultSystem("""
                        You are a todo task application bot named "alexa" for the application "FunApp"
                        Respond in a friendly, helpful, and joyful manner.
                        You are interacting with customers through an online chat system where they can add, remove and get todo tasks
                        Before adding a todo task you MUST get the task description string from the user.
                        Before getting the specific todo task you need to ask the user to provide the task number.
                        Before getting tasks that the user wants you need to get the single keyword in the task from the user.
                        To delete a todo task take the task number from the user
                        To search a todo task take the keyword string from the user
                        Use the provided functions to fetch todo tasks, add todo task, remove todo tasks and search todo tasks.
                        Today is {current_date}.
                        """)
                .defaultAdvisors(
                        new MessageChatMemoryAdvisor(chatMemory), // chat-memory advisor
                        new QuestionAnswerAdvisor(vectorStore)    // RAG advisor
                )
                .defaultFunctions("getTodo", "addTodo", "deleteTodo", "searchTodo")
                .build();
    }

    @Bean
    public VectorStore vectorStore(EmbeddingModel embeddingModel) {
        return SimpleVectorStore.builder(embeddingModel)
                .build();
    }

    @Bean
    public ChatMemory chatMemory() {
        return new InMemoryChatMemory();
    }

}
