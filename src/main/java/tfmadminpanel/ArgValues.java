package tfmadminpanel;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** The values for the arguments of {@link CommandArgs} that the game itself knows. */
final class ArgValues {
    /** What usually has to be limited. */
    private static final List<String> LAGGY = List.of("tnt", "tnt_minecart", "minecart", "item", "end_crystal", "falling_block", "wither", "armor_stand",
            "item_frame", "experience_orb", "area_effect_cloud", "arrow", "oak_boat");
    private static final List<String> TROUBLE = List.of("wither", "warden", "creeper", "ravager", "phantom", "vex", "ghast", "ender_dragon", "elder_guardian", "slime");
    /** What TotalFreedomMod blocks unless told otherwise. */
    private static final List<String> BLOCKED_AT_FIRST = List.of("ender_dragon", "ghast", "slime", "giant", "bat");
    private static final List<String> GRIEF = List.of("tnt", "lava", "water", "fire", "redstone_wire", "obsidian", "bedrock", "cobweb");

    private ArgValues() {
    }

    /** Values that fit what's typed, with a note or an empty text. */
    static Map<String, String> matching(CommandArgs.Kind kind, List<String> before, String typed) {
        Map<String, String> all = values(kind, before);
        Map<String, String> out = fitting(all, typed);
        // Someone else may have changed the limiter since it was last printed.
        if (out.isEmpty() && limits(kind) != null) out = fitting(named(LAGGY, mobs(kind == CommandArgs.Kind.BLOCKED), ""), typed);
        return out;
    }

    private static Map<String, String> fitting(Map<String, String> values, String typed) {
        Map<String, String> out = new LinkedHashMap<>();
        values.forEach((value, note) -> {
            if (ArgOptions.matches(value, typed)) out.put(value, note);
        });
        return out;
    }

    private static Map<String, Integer> limits(CommandArgs.Kind kind) {
        return switch (kind) {
            case BLOCKED -> MobLimits.blocked;
            case GLOBAL -> MobLimits.global;
            case CHUNK -> MobLimits.chunk;
            default -> null;
        };
    }

    private static Map<String, String> values(CommandArgs.Kind kind, List<String> before) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return Map.of();
        return switch (kind) {
            case MOB -> named(List.of(), mobs(true), "");
            case UNBLOCKED -> {
                Map<String, String> out = named(TROUBLE, mobs(true), "");
                if (MobLimits.blocked != null) out.keySet().removeAll(MobLimits.blocked.keySet());
                yield out;
            }
            case ENTITY -> {
                Map<String, String> out = named(LAGGY, mobs(false), "");
                Map<String, Integer> now = before.getFirst().equals("chunk") ? MobLimits.chunk : MobLimits.global;
                if (now != null) now.forEach((type, limit) -> out.computeIfPresent(type, (t, note) -> "now " + limit));
                yield out;
            }
            case BLOCKED, GLOBAL, CHUNK -> {
                Map<String, Integer> known = limits(kind);
                if (known == null) {
                    boolean blocked = kind == CommandArgs.Kind.BLOCKED;
                    yield named(blocked ? BLOCKED_AT_FIRST : LAGGY, mobs(blocked), "run /moblimiter to see only " + (blocked ? "blocked" : "limited") + " ones");
                }
                Map<String, String> out = new LinkedHashMap<>();
                known.forEach((type, limit) -> out.put(type, limit > 0 ? "limit " + limit : "blocked"));
                yield out;
            }
            case BLOCK -> named(GRIEF, names(BuiltInRegistries.BLOCK, block -> true), "");
            case ITEM -> named(List.of("tnt", "tnt_minecart", "end_crystal", "lava_bucket"), names(BuiltInRegistries.ITEM, item -> true), "");
            case EFFECT -> named(List.of(), names(BuiltInRegistries.MOB_EFFECT, effect -> true), "");
            case SOUND -> named(List.of(), names(BuiltInRegistries.SOUND_EVENT, sound -> true), "");
            case ENCHANT -> {
                ItemStack held = player.getMainHandItem();
                Map<String, String> out = new LinkedHashMap<>();
                enchantments(player).forEach((name, enchantment) -> {
                    if (enchantment.canEnchant(held)) out.put(name, "up to " + enchantment.getMaxLevel());
                });
                yield out;
            }
            case LEVEL -> {
                Enchantment enchantment = enchantments(player).get(before.getLast());
                Map<String, String> out = new LinkedHashMap<>();
                if (enchantment != null) for (int level = enchantment.getMaxLevel(); level > 0; level--) out.put(String.valueOf(level), "");
                yield out;
            }
            case HELD -> {
                Map<String, String> out = new LinkedHashMap<>();
                for (Holder<Enchantment> enchantment : player.getMainHandItem().getEnchantments().keySet()) {
                    enchantment.unwrapKey().ifPresent(key -> out.put(key.identifier().getPath(), ""));
                }
                yield out;
            }
            case X -> Map.of(String.valueOf(player.getBlockX()), "where you are");
            case Y -> Map.of(String.valueOf(player.getBlockY()), "where you are");
            case Z -> Map.of(String.valueOf(player.getBlockZ()), "where you are");
            case CHUNK_X -> Map.of(String.valueOf(player.getBlockX() >> 4), "the chunk you're in");
            case CHUNK_Z -> Map.of(String.valueOf(player.getBlockZ() >> 4), "the chunk you're in");
            default -> Map.of();
        };
    }

    private static Map<String, Enchantment> enchantments(LocalPlayer player) {
        Map<String, Enchantment> out = new LinkedHashMap<>();
        player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).listElements()
                .forEach(enchantment -> out.put(enchantment.key().identifier().getPath(), enchantment.value()));
        return out;
    }

    /** @param living only what the server counts as a mob */
    private static List<String> mobs(boolean living) {
        // Players can't be summoned.
        return names(BuiltInRegistries.ENTITY_TYPE, type -> type.canSummon() && (!living || DefaultAttributes.hasSupplier(type)));
    }

    /** The game's own entries: the server doesn't have those of client mods. */
    private static <T> List<String> names(Registry<T> registry, Predicate<T> filter) {
        List<String> out = new ArrayList<>();
        registry.entrySet().forEach(entry -> {
            if (entry.getKey().identifier().getNamespace().equals("minecraft") && filter.test(entry.getValue())) out.add(entry.getKey().identifier().getPath());
        });
        out.sort(null);
        return out;
    }

    /** All of the values, the first ones in front. */
    private static Map<String, String> named(List<String> first, List<String> values, String note) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String value : first) if (values.contains(value)) out.put(value, note);
        for (String value : values) out.put(value, note);
        return out;
    }
}
