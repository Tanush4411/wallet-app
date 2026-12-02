package com.tan.wallet_app.dtos;

import com.tan.wallet_app.entities.Transaction;
import com.tan.wallet_app.enums.TransactionType;

import java.time.Instant;

public record TransactionResponse(Long txnId, TransactionType type, Long fromAccountId,
                                  Long toAccountId, long amountPaise, Instant createdAt) {

    public static TransactionResponse from(Transaction t) {
        return new TransactionResponse(t.getId(), t.getType(), t.getFromAccountId(),
                t.getToAccountId(), t.getAmountPaise(), t.getCreatedAt());
    }
}
