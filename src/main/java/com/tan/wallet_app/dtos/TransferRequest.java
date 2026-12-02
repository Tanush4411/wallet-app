package com.tan.wallet_app.dtos;

public record TransferRequest(Long fromAccountId, Long toAccountId, long amountPaise) {
}
