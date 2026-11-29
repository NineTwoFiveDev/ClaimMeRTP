package dev.ninetwofive.claimmertp.settings;

/**
 * The {@code warmup} section.
 *
 * @param enabled        whether requests wait before teleporting
 * @param seconds        warmup length, 0..300
 * @param cancelOnMove   cancel when the player moves further than {@code moveTolerance}
 * @param moveTolerance  blocks of drift allowed, 0..16
 * @param cancelOnDamage cancel when the player takes damage
 * @param bossBar        show a boss bar countdown
 * @param actionBar      show an action bar countdown
 */
public record WarmupSettings(boolean enabled, int seconds, boolean cancelOnMove, double moveTolerance,
                             boolean cancelOnDamage, boolean bossBar, boolean actionBar) {

    /**
     * Returns whether a warmup actually happens.
     *
     * @return {@code true} if enabled with a positive length
     */
    public boolean isActive() {
        return enabled && seconds > 0;
    }
}
