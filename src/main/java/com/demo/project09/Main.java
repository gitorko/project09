package com.demo.project09;

import java.util.Scanner;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class Main {

    public static void main(String[] args) {
        SpringApplication.run(Main.class, args);
    }

    @Bean
    public CommandLineRunner runner(ChatModel chatModel) {
        return args -> {

            System.out.println("Starting..");
            ChatResponse response = chatModel.call(
                    new Prompt("Generate the names of 5 famous pirates."));
            System.out.println(response.getResults());

            Scanner scanner = new Scanner(System.in);
            while(true) {
                System.out.print("Ask Question: ");
                // Read the input string
                String inputString = scanner.nextLine();
                // Output the input string
                System.out.println("You Asked: " + inputString);
                response = chatModel.call(
                        new Prompt(inputString));
                System.out.println("LLM Response: ");
                System.out.println(response.getResults());
            }
        };
    }

}
