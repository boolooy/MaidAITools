package com.miao.maidtools.promise;

/**
 * Verifiable world snapshot for one maid at one moment, built by the glue layer every 20 ticks.
 * weather: rain|snow|clear; timeOfDay: dawn|day|dusk|night; ownerDistance: +Infinity when the owner
 * is offline or in another dimension; siteKey: key of a remembered site both stand within 8 blocks of.
 */
public record PromiseWorld(String weather, String timeOfDay, boolean together, double ownerDistance, String siteKey) {
}
