package com.socialplatform.user_service.exception;

public class InvalidCredentialsException extends RuntimeException{       // geçersiz kimlik bilgisi fırlatımı
    public InvalidCredentialsException(String message){
        super(message);
    }

}
