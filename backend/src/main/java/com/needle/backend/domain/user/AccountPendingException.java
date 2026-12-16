package com.needle.backend.domain.user;

public class AccountPendingException extends RuntimeException{
    public AccountPendingException() {
        super("가입 승인 대기 중입니다.");
    }
}
