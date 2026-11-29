package com.financetracker.core.service;

import com.financetracker.core.dto.ChangePasswordRequest;
import com.financetracker.core.dto.MeResponse;
import com.financetracker.core.model.User;
import com.financetracker.core.repository.UserRepository;
import com.financetracker.exception.InvalidRequestException;
import com.financetracker.exception.UserNotRegisteredException;
import com.financetracker.utils.ResponseConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class UserService {
    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public MeResponse getMe(UUID userId) {
        return ResponseConverter.toMeResponse(findUser(userId));
    }

    public void changePassword(UUID userId, ChangePasswordRequest request) {
        User user = findUser(userId);
        // 400, not 401: the client treats a 401 on an authenticated call as "session expired" and logs out.
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new InvalidRequestException("Current password is incorrect");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
        log.info("Password changed for user {}", userId);
    }

    private User findUser(UUID userId) {
        // A valid token for a deleted user: treat like an unknown account (maps to 401 → client logs out).
        return userRepository.findById(userId).orElseThrow(() -> new UserNotRegisteredException("User not found"));
    }
}
