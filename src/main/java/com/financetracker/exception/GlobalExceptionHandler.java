package com.financetracker.exception;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;


@RestControllerAdvice
public class GlobalExceptionHandler {
    private final static Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    //TODO: UserNoLinkedException is not handled yet. Design pending for that

    @ExceptionHandler({UserAlreadyRegisteredException.class, UserAlreadyLinkedException.class})
    public ResponseEntity<ErrorResponse> handleDuplicateEmail(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(ex.getMessage()));
    }

    @ExceptionHandler({UserNotRegisteredException.class, IncorrectPasswordException.class})
    public ResponseEntity<ErrorResponse> handleBadLogin(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(
            new ErrorResponse("Invalid email or password")
        );
    }

    @ExceptionHandler({
            InvalidStringUuidConversionException.class,
            TelegramGetUpdateException.class,
    })
    public ResponseEntity<ErrorResponse> handleStringToUuidConversionInJwt(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ErrorResponse(ex.getMessage()));
    }

    @ExceptionHandler(OAuthStateNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleInvalidStateInOAuth(OAuthStateNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse(ex.getMessage()));
    }

    @ExceptionHandler(CodeInvalidException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCode(CodeInvalidException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse(ex.getMessage()));
    }

    @ExceptionHandler(CodeExpiredException.class)
    public ResponseEntity<ErrorResponse> handleExpiredCode(CodeExpiredException ex) {
        return ResponseEntity.status(HttpStatus.GONE).body(new ErrorResponse(ex.getMessage()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrityViolation(DataIntegrityViolationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new ErrorResponse(ex.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception ex) {
        logger.error("Unhandled exception", ex); // needs a Logger field in this class, doesn't have one yet
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(new ErrorResponse("Something went wrong. Please try again."));
    }
}
