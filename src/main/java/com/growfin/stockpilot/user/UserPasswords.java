package com.growfin.stockpilot.user;

import java.nio.charset.StandardCharsets;

public final class UserPasswords {

    private UserPasswords() {
    }

    // BCrypt has a 72-byte input limit. Character counts alone miss multi-byte passwords.
    public static boolean fitsBcrypt(String password) {
        return password != null && password.indexOf(0) == -1
                && StandardCharsets.UTF_8.newEncoder().canEncode(password)
                && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }
}
