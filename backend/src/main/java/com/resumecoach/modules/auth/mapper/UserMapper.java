package com.resumecoach.modules.auth.mapper;

import com.resumecoach.modules.auth.entity.User;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface UserMapper {

    @Select("SELECT id, email, password_hash, balance_credits, frozen_credits, version, created_at FROM users WHERE email = #{email}")
    User findByEmail(@Param("email") String email);

    @Select("SELECT id, email, password_hash, balance_credits, frozen_credits, version, created_at FROM users WHERE id = #{id}")
    User findById(@Param("id") Long id);

    @Insert("INSERT INTO users (email, password_hash, balance_credits, frozen_credits) " +
            "VALUES (#{email}, #{passwordHash}, #{balanceCredits}, #{frozenCredits})")
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertUser(User user);

    @Insert("INSERT INTO credit_ledger (user_id, biz_type, biz_id, idempotency_key, delta_credits, balance_after) " +
            "VALUES (#{userId}, 'REGISTER_BONUS', #{bizId}, #{idempotencyKey}, #{deltaCredits}, #{balanceAfter}) " +
            "ON CONFLICT (idempotency_key) DO NOTHING")
    int insertRegisterBonusLedger(@Param("userId") Long userId,
                                  @Param("bizId") String bizId,
                                  @Param("idempotencyKey") String idempotencyKey,
                                  @Param("deltaCredits") int deltaCredits,
                                  @Param("balanceAfter") int balanceAfter);
}
