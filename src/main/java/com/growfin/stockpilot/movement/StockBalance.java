package com.growfin.stockpilot.movement;

final class StockBalance {

    private StockBalance() {
    }

    static long calculate(long onHand, long quantity, MovementType type, AdjustmentDirection direction) {
        if (onHand < 0 || quantity <= 0 || (type == MovementType.ADJUSTMENT && direction == null)) {
            throw new BusinessFailure("Movement or confirmed stock is invalid");
        }

        boolean increase = switch (type) {
            case IN -> true;
            case OUT -> false;
            case ADJUSTMENT -> direction == AdjustmentDirection.INCREASE;
        };
        if (increase) {
            try {
                // Normal long addition can wrap around. addExact rejects a balance outside the long range.
                return Math.addExact(onHand, quantity);
            } catch (ArithmeticException exception) {
                throw new BusinessFailure("Movement would exceed the maximum stock balance");
            }
        }
        if (quantity > onHand) {
            throw new BusinessFailure("Insufficient confirmed stock for this movement");
        }
        return onHand - quantity;
    }

    static class BusinessFailure extends RuntimeException {
        BusinessFailure(String message) {
            super(message);
        }
    }
}
