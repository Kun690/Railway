package com.life.bank.palm.service.benefit.event;

public class BenefitEventFormatException extends RuntimeException {

    public BenefitEventFormatException(String message) {
        super(message);
    }

    public BenefitEventFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
