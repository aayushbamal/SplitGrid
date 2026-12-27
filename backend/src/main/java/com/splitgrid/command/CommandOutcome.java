package com.splitgrid.command;

import com.splitgrid.common.ReceiptResponse;

public record CommandOutcome(int httpStatus, ReceiptResponse receipt, boolean replayed) {}
