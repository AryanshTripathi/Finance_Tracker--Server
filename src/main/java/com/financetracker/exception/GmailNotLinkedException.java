package com.financetracker.exception;

/** The user has not connected a Gmail account. */
public class GmailNotLinkedException extends RuntimeException {
    public GmailNotLinkedException(String message) {
        super(message);
    }
}
