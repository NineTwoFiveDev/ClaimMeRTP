package dev.ninetwofive.claimmertp.util;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.NamespacedKey;
import org.junit.jupiter.api.Test;

class TextTest {

    @Test
    void displayNames() {
        assertEquals("Cherry Grove", Text.displayName(NamespacedKey.minecraft("cherry_grove")));
        assertEquals("Plains", Text.displayName(NamespacedKey.minecraft("plains")));
        assertEquals("Deep Dark", Text.displayName(NamespacedKey.fromString("terralith:deep_dark")));
    }
}
