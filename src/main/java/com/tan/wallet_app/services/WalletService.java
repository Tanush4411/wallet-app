package com.tan.wallet_app.services;

import com.tan.wallet_app.entities.Account;
import com.tan.wallet_app.entities.Transaction;
import com.tan.wallet_app.enums.TransactionType;
import com.tan.wallet_app.repository.AccountRepository;
import com.tan.wallet_app.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class WalletService {

    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    public Account createAccount() {
        return accountRepository.save(new Account());
    }

    public Account getAccount(Long id) {
        return accountRepository.findById(id).orElseThrow(WalletService::accountNotFound);
    }

    @Transactional
    public Transaction deposit(Long accountId, long amountPaise, String idempotencyKey) {
        requirePositive(amountPaise);
        String key = normalise(idempotencyKey);

        Account account = accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(WalletService::accountNotFound);

        Optional<Transaction> replay = findReplay(key, TransactionType.DEPOSIT, null, accountId, amountPaise);
        if (replay.isPresent()) {
            return replay.get();
        }

        account.setBalancePaise(account.getBalancePaise() + amountPaise);

        return transactionRepository.save(Transaction.builder()
                .type(TransactionType.DEPOSIT)
                .toAccountId(accountId)
                .amountPaise(amountPaise)
                .idempotencyKey(key)
                .build());
    }

    @Transactional
    public Transaction transfer(Long fromId, Long toId, long amountPaise, String idempotencyKey) {
        requirePositive(amountPaise);
        if (fromId == null || toId == null || fromId.equals(toId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Transfer needs two different accounts");
        }
        String key = normalise(idempotencyKey);

        // Locked in id order so concurrent opposite transfers cannot deadlock
        Map<Long, Account> accounts = accountRepository.findAllByIdForUpdate(List.of(fromId, toId))
                .stream()
                .collect(Collectors.toMap(Account::getId, Function.identity()));
        Account from = accounts.get(fromId);
        Account to = accounts.get(toId);
        if (from == null || to == null) {
            throw accountNotFound();
        }

        // After the locks: a duplicate waits here until the first request commits, then sees it.
        // Before the balance check: a replay must return the original result, not re-evaluate it.
        Optional<Transaction> replay = findReplay(key, TransactionType.TRANSFER, fromId, toId, amountPaise);
        if (replay.isPresent()) {
            return replay.get();
        }

        if (from.getBalancePaise() < amountPaise) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Insufficient balance");
        }
        from.setBalancePaise(from.getBalancePaise() - amountPaise);
        to.setBalancePaise(to.getBalancePaise() + amountPaise);

        return transactionRepository.save(Transaction.builder()
                .type(TransactionType.TRANSFER)
                .fromAccountId(fromId)
                .toAccountId(toId)
                .amountPaise(amountPaise)
                .idempotencyKey(key)
                .build());
    }

    private Optional<Transaction> findReplay(String key, TransactionType type, Long fromId,
                                             Long toId, long amountPaise) {
        if (key == null) {
            return Optional.empty();
        }
        return transactionRepository.findByIdempotencyKey(key).map(existing -> {
            boolean sameRequest = existing.getType() == type
                    && Objects.equals(existing.getFromAccountId(), fromId)
                    && existing.getToAccountId().equals(toId)
                    && existing.getAmountPaise() == amountPaise;
            if (!sameRequest) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Idempotency-Key was already used for a different request");
            }
            return existing;
        });
    }

    private static String normalise(String idempotencyKey) {
        return idempotencyKey == null || idempotencyKey.isBlank() ? null : idempotencyKey.trim();
    }

    private static void requirePositive(long amountPaise) {
        if (amountPaise <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive");
        }
    }

    private static ResponseStatusException accountNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Account not found");
    }
}
