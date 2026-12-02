package com.tan.wallet_app.controller;


import com.tan.wallet_app.dtos.AccountCreateResponse;
import com.tan.wallet_app.dtos.DepositRequest;
import com.tan.wallet_app.dtos.TransactionResponse;
import com.tan.wallet_app.dtos.TransferRequest;
import com.tan.wallet_app.services.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountCreateResponse createAccount() {
        return AccountCreateResponse.from(walletService.createAccount());
    }

    @GetMapping("/accounts/{id}")
    public AccountCreateResponse getAccount(@PathVariable Long id) {
        return AccountCreateResponse.from(walletService.getAccount(id));
    }

    @PostMapping("/accounts/{id}/deposits")
    public TransactionResponse deposit(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody DepositRequest request) {
        return TransactionResponse.from(
                walletService.deposit(id, request.amountPaise(), idempotencyKey));
    }

    @PostMapping("/transfers")
    public TransactionResponse transfer(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody TransferRequest request) {
        return TransactionResponse.from(
                walletService.transfer(request.fromAccountId(), request.toAccountId(),
                        request.amountPaise(), idempotencyKey));
    }
}