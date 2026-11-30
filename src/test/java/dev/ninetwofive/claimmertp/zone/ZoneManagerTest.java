package dev.ninetwofive.claimmertp.zone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.ninetwofive.claimmertp.scheduler.TaskScheduler;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.World;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZoneManagerTest {

    @TempDir
    Path dir;

    private final UUID admin = UUID.randomUUID();
    private final World world = world("world");
    private final World nether = world("world_nether");
    private ZoneStorage storage;
    private ZoneManager zones;

    private static World world(String name) {
        return (World) Proxy.newProxyInstance(World.class.getClassLoader(), new Class<?>[]{World.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    /** Runs async tasks straight away so saves are visible immediately. */
    private static TaskScheduler inlineScheduler() {
        return (TaskScheduler) Proxy.newProxyInstance(TaskScheduler.class.getClassLoader(),
                new Class<?>[]{TaskScheduler.class}, (proxy, method, args) -> {
                    if (method.getName().equals("runAsync")) {
                        ((Runnable) args[0]).run();
                        return null;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @BeforeEach
    void setUp() {
        storage = new ZoneStorage(dir.resolve(ZoneStorage.FILE_NAME));
        zones = new ZoneManager(storage, inlineScheduler(), Logger.getAnonymousLogger());
    }

    @Test
    void createLookupRemoveAndPersist() throws IOException {
        assertEquals(ZoneManager.CreateResult.SELECTION_INCOMPLETE, zones.create(admin, "spawn", "world", null));
        zones.setFirst(admin, new Location(world, 10.7, 64, -3.2));
        assertEquals(ZoneManager.CreateResult.SELECTION_INCOMPLETE, zones.create(admin, "spawn", "world", null));
        zones.setSecond(admin, new Location(world, -2, 70, 5));
        assertEquals(ZoneManager.CreateResult.INVALID_NAME, zones.create(admin, "bad name", "world", null));
        assertEquals(ZoneManager.CreateResult.CREATED, zones.create(admin, "Spawn", "world", "minecraft:desert"));
        assertEquals(ZoneManager.CreateResult.EXISTS, zones.create(admin, "spawn", "world", null));

        assertTrue(zones.hasZones("WORLD"));
        assertFalse(zones.hasZones("world_nether"));
        RtpZone found = zones.zoneAt("world", 10, 64, -4);
        assertNotNull(found);
        assertEquals("spawn", found.name());
        assertNull(zones.zoneAt("world", 11, 64, 0));

        ZoneManager reloaded = new ZoneManager(storage, inlineScheduler(), Logger.getAnonymousLogger());
        reloaded.load(warning -> { });
        assertEquals(zones.zones().stream().toList(), reloaded.zones().stream().toList());

        assertTrue(zones.remove("SPAWN"));
        assertFalse(zones.remove("spawn"));
        assertTrue(storage.load(warning -> { }).isEmpty());
    }

    @Test
    void cornersMustShareAWorld() {
        zones.setFirst(admin, new Location(world, 0, 64, 0));
        zones.setSecond(admin, new Location(nether, 5, 64, 5));
        assertEquals(ZoneManager.CreateResult.DIFFERENT_WORLDS, zones.create(admin, "x", "world", null));
        zones.clearSelection(admin);
        assertNull(zones.selection(admin).first());
    }
}
