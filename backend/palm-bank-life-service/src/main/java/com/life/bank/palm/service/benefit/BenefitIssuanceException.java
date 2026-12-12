package com.life.bank.palm.service.benefit;

/** 可重试的权益发放异常。 */
public class BenefitIssuanceException extends RuntimeException {

    public BenefitIssuanceException(String message) {
        super(message);
    }
}
