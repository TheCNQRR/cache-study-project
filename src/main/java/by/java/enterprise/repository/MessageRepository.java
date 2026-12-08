package by.java.enterprise.repository;

import by.java.enterprise.model.Message;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MessageRepository extends JpaRepository<Message, Long> {
    List<Message> findByChatIdOrderByCreatedAt(Long chatId);
    List<Message> findByChatIdIn(List<Long> chatIds);

    Optional<Message> findByIdAndChatId(Long id, Long chatId);

    List<Message> findByChatIdOrderByCreatedAtDesc(Long chatId);

    Long countByChatId(Long chatId);
}
