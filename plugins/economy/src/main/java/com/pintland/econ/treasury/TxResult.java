package com.pintland.econ.treasury;

/** Outcome of a treasury operation. On failure no money moved. */
public record TxResult(Status status, long balanceAfter) {

    public enum Status {
        OK,
        UNKNOWN_TOWN,
        INSUFFICIENT_FUNDS,
        INVALID_AMOUNT,
        /** The payer's Vault account refused the withdrawal (player payers only). */
        PAYER_REFUSED,
        STORAGE_ERROR
    }

    public static TxResult ok(long balanceAfter) {
        return new TxResult(Status.OK, balanceAfter);
    }

    public static TxResult fail(Status status) {
        return new TxResult(status, -1);
    }

    public boolean success() {
        return status == Status.OK;
    }
}
