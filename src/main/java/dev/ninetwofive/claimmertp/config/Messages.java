package dev.ninetwofive.claimmertp.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.logging.Logger;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Renders entries from {@code messages.yml} with MiniMessage and sends them through Adventure.
 *
 * <p>Every message may use {@code <prefix>}, which expands to the configured prefix. Callers pass
 * their own placeholders as {@link TagResolver}s, for example
 * {@code Placeholder.unparsed("player", name)}; use {@code unparsed} for any text that comes from
 * players so it cannot inject formatting.</p>
 *
 * <p>A message set to an empty string is treated as disabled and is not sent. A route missing from
 * the file renders a visible error and is logged once, so typos are caught early.</p>
 *
 * <p>Sending is safe from any thread: Adventure audiences queue packets themselves. Placeholder
 * expansion through PlaceholderAPI, when enabled, runs on the calling thread.</p>
 */
public final class Messages {

    private static final String PREFIX_ROUTE = "prefix";

    private final ConfigManager configs;
    private final Logger logger;
    private final MiniMessage miniMessage = MiniMessage.miniMessage();
    private final Set<String> reportedMissing = ConcurrentHashMap.newKeySet();
    private volatile PlaceholderProcessor placeholders = PlaceholderProcessor.NONE;
    private volatile BooleanSupplier placeholdersEnabled = () -> false;

    /**
     * Creates a message renderer reading from the given configuration manager.
     *
     * @param configs the configuration source
     * @param logger  logger for missing-message warnings
     */
    public Messages(@NotNull ConfigManager configs, @NotNull Logger logger) {
        this.configs = Objects.requireNonNull(configs, "configs");
        this.logger = Objects.requireNonNull(logger, "logger");
    }

    /**
     * Installs a third-party placeholder processor used for player recipients.
     *
     * @param processor the processor
     * @param enabled   checked on every render, so a config reload can toggle it
     */
    public void setPlaceholderProcessor(@NotNull PlaceholderProcessor processor, @NotNull BooleanSupplier enabled) {
        this.placeholders = Objects.requireNonNull(processor, "processor");
        this.placeholdersEnabled = Objects.requireNonNull(enabled, "enabled");
    }

    /**
     * Clears the cache of reported missing routes. Call after reloading {@code messages.yml}.
     */
    public void onReload() {
        reportedMissing.clear();
    }

    /**
     * Renders a single-line message.
     *
     * @param route     dotted route, for example {@code rtp.success}
     * @param resolvers placeholders for this message
     * @return the component, or {@code null} if the message is disabled (empty)
     */
    public @Nullable Component render(@NotNull String route, @NotNull TagResolver... resolvers) {
        return render(null, route, resolvers);
    }

    /**
     * Renders a single-line message for a viewer, expanding PlaceholderAPI placeholders if the
     * viewer is a player and expansion is enabled.
     *
     * @param viewer    the recipient, or {@code null}
     * @param route     dotted route
     * @param resolvers placeholders for this message
     * @return the component, or {@code null} if the message is disabled (empty)
     */
    public @Nullable Component render(@Nullable Audience viewer, @NotNull String route,
                                      @NotNull TagResolver... resolvers) {
        String raw = rawString(route);
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        return deserialize(viewer, raw, resolvers);
    }

    /**
     * Renders a multi-line message. A plain string route is treated as a single line.
     *
     * @param viewer    the recipient, or {@code null}
     * @param route     dotted route
     * @param resolvers placeholders for every line
     * @return the lines, empty if the message is disabled or missing
     */
    public @NotNull List<Component> renderLines(@Nullable Audience viewer, @NotNull String route,
                                                @NotNull TagResolver... resolvers) {
        YamlDocument doc = configs.messages();
        if (doc.isList(route)) {
            List<String> lines = doc.getStringList(route);
            List<Component> out = new ArrayList<>(lines.size());
            for (String line : lines) {
                out.add(deserialize(viewer, line == null ? "" : line, resolvers));
            }
            return Collections.unmodifiableList(out);
        }
        Component single = render(viewer, route, resolvers);
        return single == null ? List.of() : List.of(single);
    }

    /**
     * Sends a message to an audience. Disabled (empty) messages are skipped. List messages are
     * sent one line at a time.
     *
     * @param audience  the recipient
     * @param route     dotted route
     * @param resolvers placeholders for this message
     */
    public void send(@NotNull Audience audience, @NotNull String route, @NotNull TagResolver... resolvers) {
        Objects.requireNonNull(audience, "audience");
        for (Component line : renderLines(audience, route, resolvers)) {
            audience.sendMessage(line);
        }
    }

    /**
     * Sends a message to the audience's action bar. Disabled messages are skipped.
     *
     * @param audience  the recipient
     * @param route     dotted route
     * @param resolvers placeholders for this message
     */
    public void sendActionBar(@NotNull Audience audience, @NotNull String route, @NotNull TagResolver... resolvers) {
        Component component = render(audience, route, resolvers);
        if (component != null) {
            audience.sendActionBar(component);
        }
    }

    /**
     * Parses an arbitrary MiniMessage string with the prefix and given placeholders. Used for
     * strings that live in {@code config.yml}, such as sign lines.
     *
     * @param text      MiniMessage text
     * @param resolvers placeholders
     * @return the component
     */
    public @NotNull Component parse(@NotNull String text, @NotNull TagResolver... resolvers) {
        return deserialize(null, text, resolvers);
    }

    /**
     * Formats a duration with the units under {@code cooldown.format}, for example {@code 4m 05s}
     * becomes {@code 4m 5s}. Zero units are left out; anything under a second shows as {@code 1s}.
     *
     * @param duration the duration
     * @return MiniMessage text, suitable for {@code Placeholder.parsed}
     */
    public @NotNull String formatDuration(@NotNull java.time.Duration duration) {
        YamlDocument doc = configs.messages();
        long total = Math.max(1L, (duration.toMillis() + 999L) / 1000L);
        long hours = total / 3600;
        long minutes = total % 3600 / 60;
        long seconds = total % 60;
        String separator = doc.getString("cooldown.format.separator", " ");
        List<String> parts = new ArrayList<>(3);
        if (hours > 0) {
            parts.add(unit(doc, "hours", "<value>h", hours));
        }
        if (minutes > 0) {
            parts.add(unit(doc, "minutes", "<value>m", minutes));
        }
        if (seconds > 0) {
            parts.add(unit(doc, "seconds", "<value>s", seconds));
        }
        return String.join(separator == null ? " " : separator, parts);
    }

    private static @NotNull String unit(@NotNull YamlDocument doc, @NotNull String key, @NotNull String def, long value) {
        String pattern = doc.getString("cooldown.format." + key, def);
        return (pattern == null ? def : pattern).replace("<value>", Long.toString(value));
    }

    /**
     * Returns the shared MiniMessage instance.
     *
     * @return the MiniMessage parser
     */
    public @NotNull MiniMessage miniMessage() {
        return miniMessage;
    }

    private @NotNull Component deserialize(@Nullable Audience viewer, @NotNull String raw,
                                           @NotNull TagResolver... resolvers) {
        String text = raw;
        if (viewer instanceof Player player && placeholdersEnabled.getAsBoolean()) {
            text = placeholders.apply(player, text);
        }
        TagResolver combined = TagResolver.builder()
                .resolver(Placeholder.component("prefix", prefix()))
                .resolvers(resolvers)
                .build();
        return miniMessage.deserialize(text, combined);
    }

    private @NotNull Component prefix() {
        String raw = configs.messages().getString(PREFIX_ROUTE, "");
        return raw == null || raw.isEmpty() ? Component.empty() : miniMessage.deserialize(raw);
    }

    private @Nullable String rawString(@NotNull String route) {
        YamlDocument doc = configs.messages();
        if (!doc.contains(route)) {
            if (reportedMissing.add(route)) {
                logger.warning("messages.yml is missing '" + route + "'. Delete the key's parent section to restore defaults.");
            }
            return "<red>Missing message: <white>" + miniMessage.escapeTags(route);
        }
        if (doc.isList(route)) {
            return String.join("\n", doc.getStringList(route));
        }
        return doc.getString(route, "");
    }
}
