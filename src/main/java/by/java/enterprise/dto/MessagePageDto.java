package by.java.enterprise.dto;

import java.util.List;

public record MessagePageDto(
        List<MessageDto> messages,
        Long totalCount
) {
}
