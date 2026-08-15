package com.socialplatform.user_service.exception;

public class InvalidTokenException extends  RuntimeException { // geçersiz token fırlatımı

public InvalidTokenException(String message){
    super(message);
}


}
