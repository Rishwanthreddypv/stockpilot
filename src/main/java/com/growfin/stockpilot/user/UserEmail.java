package com.growfin.stockpilot.user;

import java.util.Locale;

public final class UserEmail {

    private UserEmail() {
    }

    // One canonical form for login, account creation, and uniqueness checks.
    public static String normalize(String email) {
        return email == null ? null : email.strip().toLowerCase(Locale.ROOT);
    }
}
