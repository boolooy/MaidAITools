package com.miao.maidtools.promise;

/** One promise. Times are game ticks; resolvedAt is 0 while open. */
public record Promise(int threadId, PromiseParty by, PromiseCategory category, PromiseCondition condition,
                      long createdAt, long activeFrom, long deadline, PromiseState state, long resolvedAt,
                      int progressTicks) {
}
