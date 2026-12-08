package by.java.enterprise.dto;

public record MessageDto(
        Long id, Long chatId,
        String text, boolean edited
) {
}
