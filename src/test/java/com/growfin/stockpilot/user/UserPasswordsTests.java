package com.growfin.stockpilot.user;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserPasswordsTests {

    @Test
    void keepsNewAccountPasswordsOutOfDiagnosticStrings() {
        var request = new CreateUserRequest("Local user", "user@example.test", "test-account-secret", UserRole.STAFF);
        assertThat(request.toString()).doesNotContain(request.password());
    }

    @Test
    void rejectsValuesThatCannotBePassedToBcryptSafely() {
        assertThat(UserPasswords.fitsBcrypt(null)).isFalse();
        assertThat(UserPasswords.fitsBcrypt("before\0after")).isFalse();
        assertThat(UserPasswords.fitsBcrypt(String.valueOf((char) 0xD800))).isFalse();
        assertThat(UserPasswords.fitsBcrypt("é".repeat(36))).isTrue();
        assertThat(UserPasswords.fitsBcrypt("é".repeat(36) + "a")).isFalse();
    }
}
