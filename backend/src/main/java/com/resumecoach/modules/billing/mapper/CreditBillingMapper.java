package com.resumecoach.modules.billing.mapper;

import com.resumecoach.modules.billing.entity.CreditLedger;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

@Mapper
public interface CreditBillingMapper {

    String LEDGER_COLUMNS = "id, user_id, biz_type, biz_id, idempotency_key, delta_credits, balance_after, created_at";

    @Insert("INSERT INTO credit_ledger (user_id, biz_type, biz_id, idempotency_key, delta_credits, balance_after) " +
            "VALUES (#{userId}, #{bizType}, #{bizId}, #{idempotencyKey}, #{deltaCredits}, #{balanceAfter}) " +
            "ON CONFLICT (idempotency_key) DO NOTHING")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertLedger(CreditLedger ledger);

    @Select("SELECT COUNT(1) > 0 FROM credit_ledger WHERE idempotency_key = #{idempotencyKey}")
    boolean ledgerExists(@Param("idempotencyKey") String idempotencyKey);

    @Select("SELECT " + LEDGER_COLUMNS + " FROM credit_ledger WHERE user_id = #{userId} " +
            "ORDER BY created_at DESC, id DESC LIMIT #{limit}")
    List<CreditLedger> findRecentLedgers(@Param("userId") Long userId, @Param("limit") int limit);

    @Update("UPDATE users SET balance_credits = balance_credits - #{cost}, " +
            "frozen_credits = frozen_credits + #{cost}, version = version + 1 " +
            "WHERE id = #{userId} AND balance_credits >= #{cost}")
    int deductForFreeze(@Param("userId") Long userId, @Param("cost") int cost);

    @Update("UPDATE users SET frozen_credits = frozen_credits - #{cost}, version = version + 1 " +
            "WHERE id = #{userId} AND frozen_credits >= #{cost}")
    int consumeFrozen(@Param("userId") Long userId, @Param("cost") int cost);

    @Update("UPDATE users SET frozen_credits = frozen_credits - #{cost}, " +
            "balance_credits = balance_credits + #{cost}, version = version + 1 " +
            "WHERE id = #{userId} AND frozen_credits >= #{cost}")
    int refundFrozen(@Param("userId") Long userId, @Param("cost") int cost);

    @Update("UPDATE users SET balance_credits = balance_credits + #{credits}, version = version + 1 WHERE id = #{userId}")
    int addBalance(@Param("userId") Long userId, @Param("credits") int credits);

    @Select("SELECT balance_credits FROM users WHERE id = #{userId}")
    Integer findBalanceCredits(@Param("userId") Long userId);

    @Select("SELECT frozen_credits FROM users WHERE id = #{userId}")
    Integer findFrozenCredits(@Param("userId") Long userId);

    @Update("UPDATE cdkey_codes SET status = 'USED', used_by = #{userId}, used_at = NOW() " +
            "WHERE code = #{code} AND status = 'UNUSED'")
    int useCdkey(@Param("code") String code, @Param("userId") Long userId);

    @Select("SELECT credits FROM cdkey_codes WHERE code = #{code}")
    Integer findCdkeyCredits(@Param("code") String code);
}
