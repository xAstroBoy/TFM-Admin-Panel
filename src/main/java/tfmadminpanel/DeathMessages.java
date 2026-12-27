package tfmadminpanel;

import net.minecraft.locale.Language;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.entity.EntityTypes;
import org.jspecify.annotations.Nullable;

/**
 * Death messages that leave out the killer. A weapon can have any damage type, such as starve, and most types have
 * no text for being killed by someone: "X starved to death", or just "death.attack.starve.item" if the weapon has
 * a name. The server still sends the killer and the weapon along with the message, so they can be shown.
 */
public final class DeathMessages {
    private static final String ATTACK = "death.attack.", ITEM = ".item", PLAYER = ".player";

    private DeathMessages() {
    }

    /** The message with the killer and weapon added if they were missing, otherwise the same message. */
    public static Component complete(Component message) {
        MutableComponent own = message.getContents() instanceof TranslatableContents death ? complete(death) : null;
        boolean changed = own != null;
        MutableComponent out = own != null ? Component.empty().append(own) : MutableComponent.create(message.getContents());
        for (Component part : message.getSiblings()) {
            Component done = complete(part);
            changed |= done != part;
            out.append(done);
        }
        return changed ? out.setStyle(message.getStyle()) : message;
    }

    private static @Nullable MutableComponent complete(TranslatableContents death) {
        String key = death.getKey();
        Object[] args = death.getArgs();
        if (!key.startsWith(ATTACK) || args.length < 2) return null;
        Language language = Language.getInstance();
        String shown = language.has(key) ? language.getOrDefault(key) : death.getFallback();
        Component victim = part(args[0]), killer = part(args[1]);
        boolean self = killer.getString().equals(victim.getString());
        if (shown != null && (self || names(shown, 2))) return null;

        MutableComponent text = MutableComponent.create(death);
        if (shown == null) {
            String plain = key.endsWith(ITEM) ? key.substring(0, key.length() - ITEM.length()) : key;
            if (!language.has(plain) && plain.endsWith(PLAYER)) plain = plain.substring(0, plain.length() - PLAYER.length());
            boolean known = language.has(plain);
            shown = known ? language.getOrDefault(plain) : "";
            text = known ? Component.translatable(plain, args) : Component.empty().append(victim).append(" died");
        }
        if (!self && !names(shown, 2)) text.append(", killed by ").append(killer);
        if (args.length > 2 && key.endsWith(ITEM) && !names(shown, 3)) text.append(" using ").append(part(args[2]));
        return text;
    }

    /** Whether a translation shows this argument, as "%2$s" or as the second "%s". */
    private static boolean names(String translation, int arg) {
        return translation.contains("%" + arg + "$s") || translation.split("%s", -1).length > arg;
    }

    private static Component part(Object arg) {
        return arg instanceof Component component ? component : Component.literal(String.valueOf(arg));
    }

    /** Who killed whom, when both are players and the message says so. */
    static CreativeKillCheck.@Nullable KillInfo kill(Component message) {
        if (message.getContents() instanceof TranslatableContents death && death.getKey().startsWith(ATTACK) && death.getArgs().length >= 2) {
            String victim = playerName(part(death.getArgs()[0])), killer = playerName(part(death.getArgs()[1]));
            return victim == null || killer == null || victim.equalsIgnoreCase(killer) ? null : new CreativeKillCheck.KillInfo(victim, killer);
        }
        for (Component part : message.getSiblings()) {
            CreativeKillCheck.KillInfo kill = kill(part);
            if (kill != null) return kill;
        }
        return null;
    }

    /**
     * Whether this name in the message is a mob's. A mob can have any name, such as a player's or a single word, but
     * the game puts what it is in the name's hover text.
     */
    static boolean isMob(Component message, String name) {
        if (message.getStyle().getHoverEvent() instanceof HoverEvent.ShowEntity show && show.entity().type != EntityTypes.PLAYER
                && IntelStore.stripNoise(message.getString()).trim().equalsIgnoreCase(name)) return true;
        if (message.getContents() instanceof TranslatableContents translated) {
            for (Object arg : translated.getArgs()) {
                if (arg instanceof Component component && isMob(component, name)) return true;
            }
        }
        for (Component part : message.getSiblings()) {
            if (isMob(part, name)) return true;
        }
        return false;
    }

    /** The account name behind a shown name, which can have a prefix. Null if it isn't a player. */
    private static @Nullable String playerName(Component shown) {
        if (shown.getStyle().getClickEvent() instanceof ClickEvent.SuggestCommand suggest && suggest.command().startsWith("/tell ")) {
            return account(suggest.command().substring(6));
        }
        if (shown.getStyle().getHoverEvent() instanceof HoverEvent.ShowEntity show) {
            return show.entity().type == EntityTypes.PLAYER ? show.entity().name.map(name -> account(name.getString())).orElse(null) : null;
        }
        for (Component part : shown.getSiblings()) {
            String name = playerName(part);
            if (name != null) return name;
        }
        return null;
    }

    private static @Nullable String account(String name) {
        name = name.trim();
        return name.matches("[A-Za-z0-9_]{1,16}") ? name : null;
    }
}
