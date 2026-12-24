package com.growfin.stockpilot.error;

// Signals that the requested SKU is already in use. The global handler turns it into a 409 response.
public class DuplicateSkuException extends RuntimeException {
}
