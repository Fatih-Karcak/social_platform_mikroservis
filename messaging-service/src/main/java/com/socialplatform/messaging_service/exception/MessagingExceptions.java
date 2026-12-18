package com.socialplatform.messaging_service.exception;

public final class MessagingExceptions {

    private MessagingExceptions() {}

    /** Sohbet yok VEYA kullanıcı katılımcı değil: ikisi ayırt edilmez (varlık sızdırılmaz). */
    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) { super(message); }
    }

    public static class UnknownUserException extends RuntimeException {
        public UnknownUserException() { super("Kullanıcı bulunamadı"); }
    }

    public static class BadRequestException extends RuntimeException {
        public BadRequestException(String message) { super(message); }
    }

    public static class RateLimitedException extends RuntimeException {
        public RateLimitedException() { super("Çok hızlı mesaj gönderiyorsunuz, lütfen biraz bekleyin"); }
    }
}
