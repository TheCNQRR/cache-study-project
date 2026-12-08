package by.java.enterprise.exception;

public class ChatUnavailableException extends RuntimeException {
    public ChatUnavailableException(String msg) { super(msg); }
    public ChatUnavailableException(String msg, Throwable cause) { super(msg, cause); }
}
