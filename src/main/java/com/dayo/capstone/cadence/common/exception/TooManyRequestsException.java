package com.dayo.capstone.cadence.common.exception;

/** A 429: a rate or daily limit was reached. The message says when to try again. */
public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException(String message) {
        super(message);
    }
}
