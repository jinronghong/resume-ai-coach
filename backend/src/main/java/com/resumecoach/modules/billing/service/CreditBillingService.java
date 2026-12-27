package com.resumecoach.modules.billing.service;

import com.resumecoach.common.BizException;
import com.resumecoach.modules.billing.dto.CdkeyRedeemResponse;
import com.resumecoach.modules.billing.dto.WalletSummaryResponse;
import com.resumecoach.modules.billing.entity.CreditLedger;
import com.resumecoach.modules.billing.mapper.CreditBillingMapper;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

@Service
public class CreditBillingService {

    private static final int LEDGER_PAGE_SIZE = 20;

    private final CreditBillingMapper creditBillingMapper;
    private final RedissonClient redissonClient;
    private final TransactionTemplate transactionTemplate;

    public CreditBillingService(CreditBillingMapper creditBillingMapper,
                                RedissonClient redissonClient,
                                PlatformTransactionManager transactionManager) {
        this.creditBillingMapper = creditBillingMapper;
        this.redissonClient = redissonClient;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public void freeze(Long userId, Long taskId, int cost) {
        executeInUserLock(userId, () -> {
            String idempotencyKey = "FREEZE:" + taskId;
            // 用户锁内先查幂等流水，避免重复 freeze 调用重复扣减可用余额
            if (creditBillingMapper.ledgerExists(idempotencyKey)) {
                return null;
            }
            int affectedRows = creditBillingMapper.deductForFreeze(userId, cost);
            if (affectedRows != 1) {
                throw new BizException("积分余额不足，请先充值后再试");
            }
            Integer balanceAfter = creditBillingMapper.findBalanceCredits(userId);
            insertLedger(userId, "FREEZE", String.valueOf(taskId), idempotencyKey, -cost, balanceAfter);
            return null;
        });
    }

    public void settle(Long userId, Long taskId, int cost) {
        executeInUserLock(userId, () -> {
            Integer currentBalance = creditBillingMapper.findBalanceCredits(userId);
            // 先插幂等流水，仅当插入返回 1 时才扣减冻结积分（SETTLE 不重复减少可用余额）
            int inserted = insertLedger(userId, "SETTLE", String.valueOf(taskId),
                    "SETTLE:" + taskId, 0, currentBalance);
            if (inserted == 1) {
                int affectedRows = creditBillingMapper.consumeFrozen(userId, cost);
                if (affectedRows != 1) {
                    throw new BizException(500, "冻结积分不足，结算异常");
                }
            }
            return null;
        });
    }

    public void refund(Long userId, Long taskId, int cost) {
        executeInUserLock(userId, () -> {
            Integer currentBalance = creditBillingMapper.findBalanceCredits(userId);
            // 先插幂等流水，仅当插入返回 1 时才把冻结积分退回可用余额
            int inserted = insertLedger(userId, "REFUND", String.valueOf(taskId),
                    "REFUND:" + taskId, cost, currentBalance + cost);
            if (inserted == 1) {
                int affectedRows = creditBillingMapper.refundFrozen(userId, cost);
                if (affectedRows != 1) {
                    throw new BizException(500, "冻结积分不足，退款异常");
                }
            }
            return null;
        });
    }

    public WalletSummaryResponse getWalletSummary(Long userId) {
        Integer balance = creditBillingMapper.findBalanceCredits(userId);
        Integer frozen = creditBillingMapper.findFrozenCredits(userId);
        if (balance == null || frozen == null) {
            throw new BizException(404, "用户钱包不存在");
        }
        List<WalletSummaryResponse.LedgerItemResponse> ledgers = creditBillingMapper.findRecentLedgers(userId, LEDGER_PAGE_SIZE)
                .stream()
                .map(this::toLedgerItem)
                .toList();
        return new WalletSummaryResponse(balance, frozen, ledgers);
    }

    public CdkeyRedeemResponse redeemCdkey(Long userId, String rawCode) {
        String code = rawCode.trim();
        return transactionTemplate.execute(status -> {
            // 状态 CAS 原子核销，防并发重复刷码
            int usedRows = creditBillingMapper.useCdkey(code, userId);
            if (usedRows != 1) {
                throw new BizException("卡密不存在或已被使用");
            }
            Integer credits = creditBillingMapper.findCdkeyCredits(code);
            creditBillingMapper.addBalance(userId, credits);
            Integer balanceAfter = creditBillingMapper.findBalanceCredits(userId);
            // RECHARGE 幂等键绑定卡密本身，杜绝重复入账
            insertLedger(userId, "RECHARGE", code, "CDKEY:" + code, credits, balanceAfter);
            return new CdkeyRedeemResponse(credits, balanceAfter);
        });
    }

    private <T> T executeInUserLock(Long userId, Supplier<T> txAction) {
        // 锁必须在 TransactionTemplate 事务外部获取，并在事务提交/回滚后于 finally 释放
        RLock lock = redissonClient.getLock("lock:credit:" + userId);
        boolean locked = false;
        try {
            locked = lock.tryLock(5, TimeUnit.SECONDS);
            if (!locked) {
                throw new BizException("积分账户繁忙，请稍后重试");
            }
            return transactionTemplate.execute(status -> txAction.get());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BizException("积分操作被中断，请稍后重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    private int insertLedger(Long userId, String bizType, String bizId, String idempotencyKey,
                             int deltaCredits, Integer balanceAfter) {
        CreditLedger ledger = new CreditLedger();
        ledger.setUserId(userId);
        ledger.setBizType(bizType);
        ledger.setBizId(bizId);
        ledger.setIdempotencyKey(idempotencyKey);
        ledger.setDeltaCredits(deltaCredits);
        ledger.setBalanceAfter(balanceAfter);
        return creditBillingMapper.insertLedger(ledger);
    }

    private WalletSummaryResponse.LedgerItemResponse toLedgerItem(CreditLedger ledger) {
        return new WalletSummaryResponse.LedgerItemResponse(
                ledger.getId(), ledger.getBizType(), ledger.getBizId(),
                ledger.getDeltaCredits(), ledger.getBalanceAfter(), ledger.getCreatedAt());
    }
}
