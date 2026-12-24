package com.growfin.stockpilot.error;

import org.hibernate.exception.ConstraintViolationException;

// Spring wraps Hibernate exceptions. Check the named database constraint without parsing SQL or error text.
public final class DatabaseConstraint {

    private DatabaseConstraint() {
    }

    public static boolean matches(Throwable exception, String sqlState, String name) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation
                    && sqlState.equals(violation.getSQLState()) && name.equals(violation.getConstraintName())) {
                return true;
            }
        }
        return false;
    }
}
