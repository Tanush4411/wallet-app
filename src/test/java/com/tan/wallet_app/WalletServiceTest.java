package com.tan.wallet_app;

import com.tan.wallet_app.entities.Transaction;
import com.tan.wallet_app.enums.TransactionType;
import com.tan.wallet_app.repository.TransactionRepository;
import com.tan.wallet_app.services.WalletService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class WalletServiceTest {

    @Autowired
    private WalletService walletService;

    @Autowired
    private TransactionRepository transactionRepository;

    @Test
    void transferMovesMoneyBetweenAccounts() {
        Long from = fundedAccount(10_000);
        Long to = fundedAccount(0);

        Transaction txn = walletService.transfer(from, to, 4_000, null);

        assertEquals(TransactionType.TRANSFER, txn.getType());
        assertEquals(6_000, balance(from));
        assertEquals(4_000, balance(to));
    }

    @Test
    void transferBeyondBalanceIsRefusedAndChangesNothing() {
        Long from = fundedAccount(1_000);
        Long to = fundedAccount(500);
        long transactionsBefore = transactionRepository.count();

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> walletService.transfer(from, to, 1_001, null));

        assertEquals(422, ex.getStatusCode().value());
        assertEquals(1_000, balance(from));
        assertEquals(500, balance(to));
        assertEquals(transactionsBefore, transactionRepository.count());
    }

    @Test
    void transferOfExactBalanceIsAllowedAndLeavesZero() {
        Long from = fundedAccount(1_000);
        Long to = fundedAccount(0);

        walletService.transfer(from, to, 1_000, null);

        assertEquals(0, balance(from));
        assertEquals(1_000, balance(to));
    }

    @Test
    void sameIdempotencyKeyAppliesTransferOnce() {
        Long from = fundedAccount(10_000);
        Long to = fundedAccount(0);

        Transaction first = walletService.transfer(from, to, 4_000, "key-transfer-1");
        Transaction second = walletService.transfer(from, to, 4_000, "key-transfer-1");

        assertEquals(first.getId(), second.getId());
        assertEquals(6_000, balance(from));
        assertEquals(4_000, balance(to));
    }

    @Test
    void sameIdempotencyKeyAppliesDepositOnce() {
        Long account = fundedAccount(0);

        Transaction first = walletService.deposit(account, 2_500, "key-deposit-1");
        Transaction second = walletService.deposit(account, 2_500, "key-deposit-1");

        assertEquals(first.getId(), second.getId());
        assertEquals(2_500, balance(account));
    }

    @Test
    void reusingKeyWithDifferentRequestIsRejected() {
        Long from = fundedAccount(10_000);
        Long to = fundedAccount(0);
        walletService.transfer(from, to, 4_000, "key-conflict-1");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> walletService.transfer(from, to, 5_000, "key-conflict-1"));

        assertEquals(409, ex.getStatusCode().value());
        assertEquals(6_000, balance(from));
    }

    @Test
    void invalidAmountsAndAccountsAreRejected() {
        Long account = fundedAccount(1_000);
        Long other = fundedAccount(0);

        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> walletService.deposit(account, 0, null)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> walletService.transfer(account, other, -5, null)).getStatusCode().value());
        assertEquals(400, assertThrows(ResponseStatusException.class,
                () -> walletService.transfer(account, account, 100, null)).getStatusCode().value());
        assertEquals(404, assertThrows(ResponseStatusException.class,
                () -> walletService.transfer(account, 999_999L, 100, null)).getStatusCode().value());
    }

    @Test
    void simultaneousRequestsWithSameKeyApplyOnce() throws Exception {
        Long from = fundedAccount(10_000);
        Long to = fundedAccount(0);

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<Transaction>> futures = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            futures.add(pool.submit(() -> walletService.transfer(from, to, 4_000, "key-simultaneous-1")));
        }
        Set<Long> txnIds = new HashSet<>();
        for (Future<Transaction> future : futures) {
            txnIds.add(future.get().getId());
        }
        pool.shutdown();

        assertEquals(1, txnIds.size());
        assertEquals(6_000, balance(from));
        assertEquals(4_000, balance(to));
    }

    @Test
    void concurrentTransfersNeitherCreateNorDestroyMoney() throws Exception {
        int accountCount = 4;
        long initialEach = 10_000;
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < accountCount; i++) {
            ids.add(fundedAccount(initialEach));
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            futures.add(pool.submit(() -> {
                ThreadLocalRandom random = ThreadLocalRandom.current();
                int fromIndex = random.nextInt(accountCount);
                int toIndex = (fromIndex + 1 + random.nextInt(accountCount - 1)) % accountCount;
                try {
                    walletService.transfer(ids.get(fromIndex), ids.get(toIndex),
                            1 + random.nextLong(3_000), null);
                } catch (ResponseStatusException refused) {
                    // insufficient balance is a valid outcome under contention
                    assertEquals(422, refused.getStatusCode().value());
                }
            }));
        }
        for (Future<?> future : futures) {
            future.get(); // rethrows anything unexpected, such as a deadlock
        }
        pool.shutdown();

        long total = 0;
        for (Long id : ids) {
            long balance = balance(id);
            assertTrue(balance >= 0, "balance went negative for account " + id);
            total += balance;
        }
        assertEquals(initialEach * accountCount, total);
    }

    private Long fundedAccount(long amountPaise) {
        Long id = walletService.createAccount().getId();
        if (amountPaise > 0) {
            walletService.deposit(id, amountPaise, null);
        }
        return id;
    }

    private long balance(Long accountId) {
        return walletService.getAccount(accountId).getBalancePaise();
    }
}