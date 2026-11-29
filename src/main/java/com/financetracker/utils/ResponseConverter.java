package com.financetracker.utils;

import com.financetracker.core.dto.CategoryResponse;
import com.financetracker.core.dto.MeResponse;
import com.financetracker.core.dto.TransactionResponse;
import com.financetracker.core.dto.UserCreateResponse;
import com.financetracker.core.dto.UserLoginResponse;
import com.financetracker.core.model.Category;
import com.financetracker.core.model.Transaction;
import com.financetracker.core.model.User;

public final class ResponseConverter {
    private ResponseConverter() {}

    public static UserCreateResponse toUserCreateResponse(User user) {
        return toUserCreateResponse(user, "User Registration Successful");
    }


    public static UserCreateResponse toUserCreateResponse(User user, String responseMessage) {
        return new UserCreateResponse(
            responseMessage,
            user.getEmail(),
            user.getDisplayName()
        );
    }

    public static UserLoginResponse toUserLoginResponse(String token) {
        return new UserLoginResponse(token);
    }

    public static MeResponse toMeResponse(User user) {
        return new MeResponse(user.getId(), user.getEmail(), user.getDisplayName());
    }

    public static TransactionResponse toTransactionResponse(Transaction t) {
        return new TransactionResponse(
            t.getId(),
            t.getAmount(),
            t.getCurrency(),
            t.getTransactionDate(),
            t.getTransactionTimestamp(),
            t.getCounterParty(),
            t.getDescription(),
            t.getType(),
            t.getCategorizationStatus(),
            t.getCategoryId(),
            t.getSource(),
            t.getCreatedAt()
        );
    }

    public static CategoryResponse toCategoryResponse(Category c) {
        return new CategoryResponse(c.getId(), c.getName(), c.getType(), c.isDefault());
    }
}
