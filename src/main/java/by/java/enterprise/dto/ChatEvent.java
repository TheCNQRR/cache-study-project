package by.java.enterprise.dto;

public record ChatEvent(
        Long messageId,
        String type, String payload
) {
}
