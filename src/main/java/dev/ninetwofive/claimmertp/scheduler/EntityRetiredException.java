package dev.ninetwofive.claimmertp.scheduler;

import java.io.Serial;
import java.util.UUID;
import org.bukkit.entity.Entity;
import org.jetbrains.annotations.NotNull;

/**
 * Signals that an entity was removed (died, unloaded, or its player logged out) before work
 * scheduled on it could run.
 */
public final class EntityRetiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID entityId;

    /**
     * Creates the exception for an entity.
     *
     * @param entity the entity that was retired
     */
    public EntityRetiredException(@NotNull Entity entity) {
        super("Entity " + entity.getUniqueId() + " was removed before the task could run", null, false, false);
        this.entityId = entity.getUniqueId();
    }

    /**
     * Returns the unique id of the retired entity.
     *
     * @return the entity's UUID
     */
    public @NotNull UUID getEntityId() {
        return entityId;
    }
}
