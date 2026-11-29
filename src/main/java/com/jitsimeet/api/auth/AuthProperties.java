package com.jitsimeet.api.auth;

public class AuthProperties {
    public static final int BCRYPT_WORK_FACTOR = 12;
    public static final int ACCOUNT_MAX_LENGTH = 64;
    public static final int NAME_MAX_LENGTH = 100;
    public static final int PASSWORD_MAX_LENGTH = 72;
    public static final String ACCOUNT_PATTERN = "^[A-Za-z0-9._@+-]+$";
}
