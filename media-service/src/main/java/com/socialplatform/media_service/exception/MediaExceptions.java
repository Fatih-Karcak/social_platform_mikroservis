package com.socialplatform.media_service.exception;

public final class MediaExceptions {

    private MediaExceptions() {}

    public static class InvalidMediaException extends RuntimeException {
        public InvalidMediaException(String message) { super(message); }
    }

    public static class NotFoundException extends RuntimeException {
        public NotFoundException(String message) { super(message); }
    }

    public static class ForbiddenException extends RuntimeException {
        public ForbiddenException(String message) { super(message); }
    }
}
