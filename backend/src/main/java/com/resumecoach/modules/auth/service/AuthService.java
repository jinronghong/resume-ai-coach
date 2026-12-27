package com.resumecoach.modules.auth.service;

import com.resumecoach.common.BizException;
import com.resumecoach.common.JwtUtil;
import com.resumecoach.modules.auth.dto.LoginRequest;
import com.resumecoach.modules.auth.dto.RegisterRequest;
import com.resumecoach.modules.auth.dto.UserMeResponse;
import com.resumecoach.modules.auth.entity.User;
import com.resumecoach.modules.auth.mapper.UserMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final int REGISTER_BONUS_CREDITS = 20;

    private final UserMapper userMapper;
    private final JwtUtil jwtUtil;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthService(UserMapper userMapper, JwtUtil jwtUtil) {
        this.userMapper = userMapper;
        this.jwtUtil = jwtUtil;
    }

    @Transactional
    public String register(RegisterRequest request) {
        String email = request.email().trim().toLowerCase();
        if (userMapper.findByEmail(email) != null) {
            throw new BizException("该邮箱已注册");
        }

        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setBalanceCredits(REGISTER_BONUS_CREDITS);
        user.setFrozenCredits(0);
        try {
            userMapper.insertUser(user);
        } catch (DuplicateKeyException e) {
            throw new BizException("该邮箱已注册");
        }

        userMapper.insertRegisterBonusLedger(
                user.getId(),
                String.valueOf(user.getId()),
                "REGISTER:" + user.getId(),
                REGISTER_BONUS_CREDITS,
                REGISTER_BONUS_CREDITS
        );
        return jwtUtil.generateToken(user.getId());
    }

    public String login(LoginRequest request) {
        String email = request.email().trim().toLowerCase();
        User user = userMapper.findByEmail(email);
        if (user == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BizException(401, "邮箱或密码错误");
        }
        return jwtUtil.generateToken(user.getId());
    }

    public UserMeResponse getCurrentUser(Long userId) {
        User user = userMapper.findById(userId);
        if (user == null) {
            throw new BizException(401, "用户不存在或已注销");
        }
        return new UserMeResponse(user.getId(), user.getEmail(), user.getBalanceCredits(), user.getFrozenCredits());
    }
}
