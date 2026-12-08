package by.java.enterprise.service;

import by.java.enterprise.client.ChatClient;
import by.java.enterprise.dto.ChatEvent;
import by.java.enterprise.dto.MessageDto;
import by.java.enterprise.dto.MessagePageDto;
import by.java.enterprise.exception.ChatUnavailableException;
import by.java.enterprise.exception.NotFoundException;
import by.java.enterprise.exception.StorageUnavailableException;
import by.java.enterprise.exception.ValidationException;
import by.java.enterprise.model.Message;
import by.java.enterprise.repository.MessageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.function.Supplier;

@Service
public class ReactiveMessageService {

    private static final Logger log = LoggerFactory.getLogger(ReactiveMessageService.class);

    private final MessageRepository repository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ChatClient chatClient;

    public ReactiveMessageService(MessageRepository repository,
                                  KafkaTemplate<String, Object> kafkaTemplate,
                                  ChatClient chatClient) {
        this.repository = repository;
        this.kafkaTemplate = kafkaTemplate;
        this.chatClient = chatClient;
    }

    private <T> Mono<T> blocking(Supplier<T> supplier) {
        return Mono.fromSupplier(supplier).subscribeOn(Schedulers.boundedElastic());
    }

    public Mono<MessageDto> byId(long chatId, long messageId) {
        return blocking(() -> repository.findByIdAndChatId(messageId, chatId))
                .flatMap(Mono::justOrEmpty)
                .switchIfEmpty(Mono.error(new NotFoundException("message not found")))
                .doOnError(NotFoundException.class, e ->
                        log.warn("Message not found: chat={}, id={}", chatId, messageId))
                .onErrorMap(DataAccessException.class, ex -> {
                    log.error("Storage unavailable: chat={}, id={}", chatId, messageId, ex);
                    return new StorageUnavailableException("message store is down", ex);
                })
                .flatMap(this::toDtoReactive);
    }

    public Mono<MessageDto> create(long chatId, long userId, String text, String clientMessageId) {
        if (text == null || text.isBlank()) {
            return Mono.error(new ValidationException("Text cannot be empty"));
        }

        return blocking(() -> {
            Message msg = new Message();
            msg.setText(text);
            msg.setCreatedAt(LocalDateTime.now());
            return repository.save(msg);
        })
                .flatMap(savedMsg -> {
                    ChatEvent event = new ChatEvent(savedMsg.getId(), "new", text);

                    Mono<Void> kafkaSend = Mono.fromFuture(
                                    () -> kafkaTemplate.send("chat.messages", savedMsg.getId().toString(), event))
                            .then()
                            .retryWhen(Retry.backoff(3, Duration.ofMillis(100))
                                    .maxBackoff(Duration.ofSeconds(1))
                                    .filter(this::isRetryable))
                            .doOnError(ex -> log.error("Kafka publish failed for clientMsgId={}", clientMessageId, ex));

                    return kafkaSend.thenReturn(savedMsg);
                })
                .flatMap(this::toDtoReactive);
    }

    private boolean isRetryable(Throwable ex) {
        return !(ex instanceof ValidationException);
    }

    public Flux<MessageDto> feed(long chatId) {
        return blocking(() -> repository.findByChatIdOrderByCreatedAtDesc(chatId))
                .flatMapMany(Flux::fromIterable)
                .filter(msg -> msg.getText() != null && !msg.getText().isBlank())
                .take(50)
                .flatMap(this::toDtoReactive);
    }

    public Flux<String> feedOrderedConcat(List<String> texts) {
        return Flux.fromIterable(texts).concatMap(this::simulateNetworkDelay);
    }

    public Flux<String> feedOrderedFlat(List<String> texts) {
        return Flux.fromIterable(texts).flatMap(this::simulateNetworkDelay);
    }

    private Mono<String> simulateNetworkDelay(String text) {
        return Mono.just(text.toUpperCase()).delayElement(Duration.ofMillis(text.length() * 10L));
    }

    public Mono<MessagePageDto> page(long chatId) {
        Mono<List<MessageDto>> messagesMono = feed(chatId).collectList().timeout(Duration.ofMillis(300));
        Mono<Long> countMono = blocking(() -> repository.countByChatId(chatId)).timeout(Duration.ofMillis(300));

        return Mono.zip(messagesMono, countMono)
                .map(tuple -> new MessagePageDto(tuple.getT1(), tuple.getT2()));
    }

    public Flux<ChatEvent> events(long chatId) {
        Flux<ChatEvent> newMessages = feed(chatId)
                .map(dto -> new ChatEvent(dto.id(), "new", dto.text()));
        Flux<ChatEvent> edits = Flux.just(new ChatEvent(999L, "edit", "new text"))
                .delayElements(Duration.ofMillis(10));

        return Flux.merge(newMessages, edits).take(1000);
    }

    private Mono<MessageDto> toDtoReactive(Message msg) {
        Long chatId = msg.getChat().getId();

        return chatClient.fetchChat(chatId)
                .doOnNext(c -> log.debug("Message {} resolved in chat '{}' (public={})",
                        msg.getId(), c.title(), c.isPublic()))
                .map(chat -> new MessageDto(msg.getId(), chatId, msg.getText(), chat.isPublic()))
                .onErrorResume(ChatUnavailableException.class, e -> {
                    log.warn("Chat-service fallback for message {} (chat {}): {}",
                            msg.getId(), chatId, e.getMessage());
                    return Mono.just(new MessageDto(msg.getId(), chatId, msg.getText(), false));
                });
    }
}
