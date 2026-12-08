package by.java.enterprise.dto;

public record ChatDto(
        long id,
        String title,
        boolean isPublic,
        int memberCount
) {
}
