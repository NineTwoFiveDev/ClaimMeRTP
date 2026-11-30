package dev.ninetwofive.claimmertp.settings;

/**
 * The {@code economy} section.
 *
 * @param enabled         whether teleports cost money (needs NineTwoFiveBanking; without it RTP is free)
 * @param cost            default cost, at least 0
 * @param refundOnFailure refund when the search fails or the warmup is cancelled
 * @param chargeUpfront   charge when the request starts instead of after the teleport
 */
public record EconomySettings(boolean enabled, double cost, boolean refundOnFailure, boolean chargeUpfront) {
}
