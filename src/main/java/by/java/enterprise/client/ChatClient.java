package by.java.enterprise.client;

import by.java.enterprise.dto.ChatDto;
import by.java.enterprise.exception.ChatUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.TimeoutException;

@Component
public class ChatClient {

    private static final Logger log = LoggerFactory.getLogger(ChatClient.class);
    private static final Duration TIMEOUT = Duration.ofMillis(800);

    private final WebClient webClient;

    public ChatClient(WebClient chatWebClient) {
        this.webClient = chatWebClient;
    }

    public Mono<ChatDto> fetchChat(long chatId) {
        return webClient.get()
                .uri("/api/chats/{id}", chatId)
                .retrieve()
                .onStatus(HttpStatusCode::isError, response ->
                        response.bodyToMono(String.class)
                                .defaultIfEmpty("")
                                .flatMap(body -> Mono.error(new ChatUnavailableException(
                                        "chat-service " + response.statusCode() + ": " + body))))
                .bodyToMono(ChatDto.class)
                .timeout(TIMEOUT)
                .onErrorMap(TimeoutException.class,
                        e -> new ChatUnavailableException("chat-service timeout after 800ms", e))
                .onErrorMap(WebClientRequestException.class,
                        e -> new ChatUnavailableException("chat-service unreachable: " + e.getMessage(), e))
                .doOnError(e -> log.warn("fetchChat failed for chatId={}: {}", chatId, e.getMessage()));
    }
}