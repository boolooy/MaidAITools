package com.miao.maidtools.promise;

/** Promise lifecycle. PROPOSED/ACTIVE are open (stored in the active list); the rest are history. */
public enum PromiseState {
    PROPOSED,
    ACTIVE,
    KEPT,
    LAPSED,
    DECLINED,
    CANCELLED
}
