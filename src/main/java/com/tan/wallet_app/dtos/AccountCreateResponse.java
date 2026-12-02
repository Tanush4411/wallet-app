package com.tan.wallet_app.dtos;

import com.tan.wallet_app.entities.Account;

public record AccountCreateResponse(Long accId, long balancePaise) {

    public static AccountCreateResponse from(Account account) {
        return new AccountCreateResponse(account.getId(), account.getBalancePaise());
    }
}