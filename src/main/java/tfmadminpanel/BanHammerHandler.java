package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Client-side TF Ban Hammer & Whack-to-Command handler.
 *
 * <p>Supports two ways to run commands on a hit player:
 * <ol>
 *   <li><b>Bound items</b>: see {@link ItemBinds}. The older {@code custom_data.tfm_tool} and
 *       {@code custom_data.tfm_cmd} (e.g. from Infinity Item Editor's TF Admin Toolkit) are read as well.</li>
 *   <li><b>Client-side Whack Mode</b> ({@code /banhammer whack} + {@code /banhammer cmd <cmd>}):
 *       whacking any player runs/prefills the configured command on the hit player.</li>
 * </ol>
 *
 * <p>Holding Shift while whacking flips {@code run} &harr; {@code prefill}.
 * The older tags are taken off an item before it's dropped, so nobody else gets them. Binds saved on an item in the
 * bind editor stay on it: that's how they're shared.
 */
public final class BanHammerHandler {
    public static final String TAG_TOOL = "tfm_tool";
    public static final String TAG_CMD_SHORT = "tfm_cmd";
    private static final long COOLDOWN_MS = 600L;

    private static final Map<String, Long> LAST_TRIGGER = new ConcurrentHashMap<>();

    private BanHammerHandler() {
    }

    public static void register() {
        LoaderPlatform.registerBanHammerCommand(
                BanHammerHandler::cmdStatus,
                BanHammerHandler::cmdToggle,
                BanHammerHandler::cmdWhack,
                BanHammerHandler::cmdSetWhackCmd,
                BanHammerHandler::cmdBind,
                BanHammerHandler::cmdUnbind,
                ItemBinds::allowWaiting
        );
    }

    /** Called from MultiPlayerGameModeMixin on left-click attack(player, target). Returns true to cancel vanilla hit. */
    public static boolean onAttackPlayer(Player player, Entity target) {
        return handleHit(player, target, true);
    }

    /** Called from MultiPlayerGameModeMixin on right-click interact(player, target, hit, hand). Returns true to cancel vanilla interact. */
    public static boolean onInteractPlayer(Player player, Entity target, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return false;
        return handleHit(player, target, false);
    }

    private static boolean handleHit(Player player, Entity target, boolean isAttack) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || player != mc.player) return false;
        boolean isPlayer = target instanceof Player;
        ItemBinds.Trigger trigger = isAttack
                ? (isPlayer ? ItemBinds.Trigger.HIT_PLAYER : ItemBinds.Trigger.HIT_ENTITY)
                : (isPlayer ? ItemBinds.Trigger.USE_PLAYER : ItemBinds.Trigger.USE_ENTITY);
        if (ItemBinds.fire(trigger, ItemBinds.Target.of(target))) return true;
        if (!isAttack && ItemBinds.useToolOn(target, trigger)) return true;
        if (!(target instanceof Player hitPlayer) || hitPlayer == mc.player) return false;

        AdminPresets.Data data = AdminPresets.get();
        // An item with its own binds keeps the general whack command out of it.
        if (data.banHammerEnabled && !ItemBinds.find(player.getMainHandItem()).binds().isEmpty()) return false;

        // Generic client-side Whack-to-Command option (left-click only)
        if (isAttack && data.whackCommandEnabled && data.whackCommand != null && !data.whackCommand.isBlank()) {
            return fireOnPlayer(mc, hitPlayer, data.whackCommand, !data.whackPrefill, "Whack Cmd", player.isShiftKeyDown());
        }

        return false;
    }

    private static boolean fireOnPlayer(Minecraft mc, Player hitPlayer, String template, boolean runByDefault, String label, boolean shiftFlip) {
        String targetName = hitPlayer.getGameProfile().name();
        if (targetName == null || targetName.isBlank()) return false;

        long now = System.currentTimeMillis();
        String key = targetName.toLowerCase(Locale.ROOT);
        Long prev = LAST_TRIGGER.get(key);
        if (prev != null && now - prev < COOLDOWN_MS) {
            return true; // Still cancel vanilla attack during debounce window
        }
        LAST_TRIGGER.put(key, now);

        AdminPresets.targetPlayer = targetName;
        String trimmed = template.trim();

        // Special internal TFM actions
        if (trimmed.equalsIgnoreCase("@smartph")) {
            SmartPhLookup.run(targetName);
            notifyOverlay(mc, "[" + label + "] Smart PH -> " + targetName, ChatFormatting.AQUA);
            return true;
        }
        if (trimmed.equalsIgnoreCase("@smartalts")) {
            SmartPhLookup.runAlts(targetName);
            notifyOverlay(mc, "[" + label + "] Smart Alts -> " + targetName, ChatFormatting.AQUA);
            return true;
        }
        if (trimmed.equalsIgnoreCase("@iplookup")) {
            IpLookupService.lookupPlayerOrIp(targetName);
            notifyOverlay(mc, "[" + label + "] IP Lookup -> " + targetName, ChatFormatting.AQUA);
            return true;
        }
        if (trimmed.equalsIgnoreCase("@ck")) {
            CreativeKillCheck.check(targetName);
            notifyOverlay(mc, "[" + label + "] Creative Kill Check -> " + targetName, ChatFormatting.GOLD);
            return true;
        }

        String resolved = resolveTemplate(trimmed, targetName);
        if (resolved.startsWith("/")) resolved = resolved.substring(1);
        resolved = resolved.trim();
        if (resolved.isEmpty()) return false;

        boolean shouldRun = shiftFlip ? !runByDefault : runByDefault;
        if (shouldRun) {
            if (mc.getConnection() != null) {
                mc.getConnection().sendCommand(resolved);
                notifyOverlay(mc, "[" + label + "] Whacked " + targetName + " -> /" + resolved, ChatFormatting.RED);
                sendWhackReceipt(mc, label, targetName, resolved);
            }
        } else {
            ChatPrefill.prefill(mc, resolved + " ");
            notifyOverlay(mc, "[" + label + "] Prefilled /" + resolved, ChatFormatting.YELLOW);
        }
        return true;
    }

    /** Prints a client-side chat receipt showing who was whacked + clickable Undo button(s) to reverse it. */
    static void sendWhackReceipt(Minecraft mc, String label, String targetName, String resolvedCmd) {
        if (mc.player == null) return;
        MutableComponent msg = Component.literal("[" + label + "] ")
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD)
                .append(Component.literal("Whacked ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(targetName).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                .append(Component.literal(" -> ").withStyle(ChatFormatting.DARK_GRAY))
                .append(Component.literal("/" + resolvedCmd).withStyle(ChatFormatting.YELLOW));

        String lower = resolvedCmd.toLowerCase(Locale.ROOT);
        String[] parts = resolvedCmd.split("\\s+");
        String base = parts.length > 0 ? parts[0].toLowerCase(Locale.ROOT) : "";

        switch (base) {
            case "gtfo", "ban", "noob", "tempban", "tban" -> {
                msg.append(undoRunButton(" [Undo /unban -r]", "/unban -r " + targetName, "Unban " + targetName + " and restore rolled-back builds", ChatFormatting.GREEN));
                msg.append(undoRunButton(" [Unban]", "/unban " + targetName, "Unban " + targetName + " (without restore)", ChatFormatting.AQUA));
            }
            case "banip" -> {
                String arg = parts.length > 1 ? parts[1] : targetName;
                msg.append(undoRunButton(" [Undo /unbanip]", "/unbanip " + arg, "Unban IP/range: " + arg, ChatFormatting.GREEN));
            }
            case "permban" -> {
                String arg = parts.length > 2 ? parts[2] : (parts.length > 1 ? parts[1] : targetName);
                msg.append(undoRunButton(" [Undo /permban remove]", "/permban remove " + arg, "Remove permban for " + arg, ChatFormatting.GREEN));
            }
            case "banname" -> msg.append(undoRunButton(" [Undo /unban]", "/unban " + targetName, "Unban username " + targetName, ChatFormatting.GREEN));
            case "freeze" -> msg.append(undoRunButton(" [Undo /freeze off]", "/freeze " + targetName + " off", "Unfreeze " + targetName, ChatFormatting.GREEN));
            case "cage" -> msg.append(undoRunButton(" [Undo /cage -s]", "/cage -s " + targetName, "Uncage " + targetName, ChatFormatting.GREEN));
            case "stfu" -> msg.append(undoRunButton(" [Undo /stfu]", "/stfu " + targetName, "Unmute " + targetName, ChatFormatting.GREEN));
            case "lockup" -> msg.append(undoRunButton(" [Undo /lockup off]", "/lockup off " + targetName, "Release " + targetName + " from lockup", ChatFormatting.GREEN));
            default -> {
                if (lower.startsWith("kick") || lower.startsWith("smite")) {
                    msg.append(undoSuggestButton(" [Warn]", "/warn " + targetName + " ", ChatFormatting.GOLD));
                }
            }
        }
        mc.player.sendSystemMessage(msg);
    }

    private static MutableComponent undoRunButton(String label, String cmd, String tooltip, ChatFormatting color) {
        return Component.literal(label).withStyle(Style.EMPTY
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent.RunCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.literal(tooltip + " (" + cmd + ")").withStyle(color))));
    }

    private static MutableComponent undoSuggestButton(String label, String cmd, ChatFormatting color) {
        return Component.literal(label).withStyle(Style.EMPTY
                .withColor(color)
                .withBold(true)
                .withClickEvent(new ClickEvent.SuggestCommand(cmd))
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.literal("Prefill: " + cmd).withStyle(color))));
    }

    private static String resolveTemplate(String template, String targetName) {
        String ip = IntelStore.ipFor(targetName);
        if (ip == null) ip = "";
        String r24 = ip.isEmpty() ? "" : AdminPresets.toRange24(ip);
        String self = Minecraft.getInstance().player != null
                ? Minecraft.getInstance().player.getGameProfile().name() : "";

        String out = template
                .replace("{player}", targetName)
                .replace("{target}", targetName)
                .replace("{ip}", ip.isEmpty() ? targetName : ip)
                .replace("{range24}", r24.isEmpty() ? targetName : r24)
                .replace("{reason}", AdminPresets.reason == null ? "" : AdminPresets.reason)
                .replace("{duration}", AdminPresets.duration == null ? "1h" : AdminPresets.duration)
                .replace("{self}", self);

        // If user wrote a bare command like "gtfo" or "smite" with no placeholder, append the hit player automatically
        if (!template.contains("{player}") && !template.contains("{target}") && !template.contains("{ip}") && !template.contains("{range24}")) {
            out = out + " " + targetName;
        }
        return out.replaceAll("\\s+", " ").trim();
    }

    /**
     * Strips tfm_binds / tfm_tool / tfm_cmd from the CUSTOM_DATA of a stack that is dropped, unless its binds were
     * saved on it to stay. Returns true if a bind was removed.
     */
    private static boolean stripBind(ItemStack stack) {
        if (stack == null || stack.isEmpty() || ItemBinds.keepsBinds(stack)) return false;
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null || cd.isEmpty()) return false;
        CompoundTag root = cd.copyTag();
        if (!root.contains(TAG_TOOL) && !root.contains(TAG_CMD_SHORT) && !root.contains(ItemBinds.TAG)) return false;

        ItemBinds.write(root, java.util.List.of());
        if (root.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        } else {
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
        }
        return true;
    }

    /** Called before Q / Ctrl+Q dropItem(player, fullStack). */
    public static void onDropHeldItem(MultiPlayerGameMode gameMode, LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        if (stripBind(held)) {
            // In Creative mode, sync the stripped stack to the server slot first so the dropped entity has NO bind!
            if (player.isCreative()) {
                int creativeSlot = 36 + player.getInventory().getSelectedSlot();
                gameMode.handleCreativeModeItemAdd(held.copy(), creativeSlot);
            }
            notifyOverlay(Minecraft.getInstance(), "[TFM] Tool bind deleted on drop.", ChatFormatting.GRAY);
        }
    }

    /** Called at HEAD of handleCreativeModeItemDrop(ItemStack). */
    public static void onCreativeDrop(ItemStack stack) {
        if (stripBind(stack)) {
            notifyOverlay(Minecraft.getInstance(), "[TFM] Tool bind deleted on drop.", ChatFormatting.GRAY);
        }
    }

    /** Called at HEAD of handleContainerInput when throwing an item out of an inventory. */
    public static void onContainerInput(MultiPlayerGameMode gameMode, int containerId, int slotNum, ContainerInput input, Player player) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || player != mc.player) return;
        AbstractContainerMenu menu = player.containerMenu;
        if (menu == null || menu.containerId != containerId) return;

        if (input == ContainerInput.THROW && slotNum >= 0 && slotNum < menu.slots.size()) {
            Slot slot = menu.slots.get(slotNum);
            ItemStack stack = slot.getItem();
            if (stripBind(stack)) {
                if (player.isCreative() && menu == player.inventoryMenu) {
                    gameMode.handleCreativeModeItemAdd(stack.copy(), slotNum);
                }
                notifyOverlay(mc, "[TFM] Tool bind deleted on drop.", ChatFormatting.GRAY);
            }
        } else if (slotNum == -999) {
            ItemStack carried = menu.getCarried();
            if (stripBind(carried)) {
                notifyOverlay(mc, "[TFM] Tool bind deleted on drop.", ChatFormatting.GRAY);
            }
        }
    }

    // ---------------------------------------------------------------- /banhammer commands

    private static Component cmdStatus() {
        AdminPresets.Data d = AdminPresets.get();
        Minecraft mc = Minecraft.getInstance();
        String heldInfo = "none";
        if (mc.player != null) {
            ItemBinds.Found found = ItemBinds.find(mc.player.getMainHandItem());
            if (!found.binds().isEmpty()) {
                heldInfo = found.binds().size() + " bind(s)" + (ItemBinds.mayRun(found) ? "" : ", not allowed yet");
            }
        }
        return Component.literal("[BanHammer] ")
                .withStyle(ChatFormatting.GOLD)
                .append(Component.literal("Tools: " + (d.banHammerEnabled ? "ON" : "OFF")
                        + " | Whack Mode: " + (d.whackCommandEnabled ? "ON" : "OFF")
                        + " (" + (d.whackPrefill ? "prefill" : "run") + ": /" + d.whackCommand + ")"
                        + " | Held: " + heldInfo).withStyle(ChatFormatting.WHITE));
    }

    private static Component cmdToggle() {
        AdminPresets.Data d = AdminPresets.get();
        d.banHammerEnabled = !d.banHammerEnabled;
        AdminPresets.save();
        return Component.literal("[BanHammer] Item Binds " + (d.banHammerEnabled ? "ENABLED" : "DISABLED"))
                .withStyle(d.banHammerEnabled ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    private static Component cmdWhack(@Nullable String arg) {
        AdminPresets.Data d = AdminPresets.get();
        if (arg == null || arg.isBlank()) {
            d.whackCommandEnabled = !d.whackCommandEnabled;
        } else {
            switch (arg.trim().toLowerCase(Locale.ROOT)) {
                case "on", "true" -> d.whackCommandEnabled = true;
                case "off", "false" -> d.whackCommandEnabled = false;
                case "run", "auto" -> {
                    d.whackCommandEnabled = true;
                    d.whackPrefill = false;
                }
                case "prefill", "fill" -> {
                    d.whackCommandEnabled = true;
                    d.whackPrefill = true;
                }
                default -> d.whackCommandEnabled = !d.whackCommandEnabled;
            }
        }
        AdminPresets.save();
        return Component.literal("[BanHammer] Whack-to-Command: "
                        + (d.whackCommandEnabled ? "ON" : "OFF")
                        + " (" + (d.whackPrefill ? "prefill" : "INSTANT RUN") + ": /" + d.whackCommand + ")")
                .withStyle(d.whackCommandEnabled ? ChatFormatting.GREEN : ChatFormatting.GRAY);
    }

    private static Component cmdSetWhackCmd(String rawCmd) {
        String cmd = rawCmd.trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1).trim();
        if (cmd.isEmpty()) {
            return Component.literal("[BanHammer] Usage: /banhammer cmd <command> (e.g. gtfo {player})").withStyle(ChatFormatting.RED);
        }
        AdminPresets.Data d = AdminPresets.get();
        d.whackCommand = cmd;
        d.whackCommandEnabled = true;
        AdminPresets.save();
        return Component.literal("[BanHammer] Whack command set to: /" + cmd + " (" + (d.whackPrefill ? "prefill" : "INSTANT RUN") + ")")
                .withStyle(ChatFormatting.GREEN);
    }

    private static Component cmdBind(String rawCmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return Component.literal("[BanHammer] Not in-game.").withStyle(ChatFormatting.RED);
        }
        ItemStack held = mc.player.getMainHandItem();
        if (held.isEmpty()) {
            return Component.literal("[BanHammer] Hold an item in your main hand to bind.").withStyle(ChatFormatting.RED);
        }
        String cmd = rawCmd.trim();
        if (cmd.startsWith("/")) cmd = cmd.substring(1).trim();
        if (cmd.isEmpty()) {
            return Component.literal("[BanHammer] Usage: /banhammer bind <command> (e.g. gtfo {player})").withStyle(ChatFormatting.RED);
        }

        cmd = ItemBinds.withPlayer(cmd);
        java.util.List<ItemBinds.Bind> binds = java.util.List.of(
                ItemBinds.Bind.of(ItemBinds.Trigger.HIT_PLAYER, cmd.startsWith("@") ? cmd : "/" + cmd));
        ItemBinds.Scope scope = ItemBinds.canChangeHeld() ? ItemBinds.Scope.ITEM
                : ItemBinds.nameOf(held) != null ? ItemBinds.Scope.NAME : ItemBinds.Scope.TYPE;
        ItemBinds.Saved saved = ItemBinds.save(mc.player, held, scope, binds, null);
        if (!saved.ok()) return saveFailed(saved);
        return Component.literal("[BanHammer] Bound " + binds.getFirst().actions.getFirst() + " to " + describe(held, scope)
                        + " (whack=run, Shift+whack=prefill)")
                .withStyle(ChatFormatting.GREEN);
    }

    private static String describe(ItemStack stack, ItemBinds.Scope scope) {
        return switch (scope) {
            case ITEM -> "this item";
            case ID -> "this item, only for you";
            case NAME -> "\"" + ItemBinds.nameOf(stack) + "\"";
            case TYPE -> "every " + ItemBinds.typeName(stack);
        };
    }

    private static Component saveFailed(ItemBinds.Saved saved) {
        return Component.literal("[BanHammer] Nothing changed: " + saved.message()).withStyle(ChatFormatting.RED);
    }

    private static Component cmdUnbind() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return Component.literal("[BanHammer] Not in-game.").withStyle(ChatFormatting.RED);
        }
        ItemStack held = mc.player.getMainHandItem();
        ItemBinds.Found found = ItemBinds.find(held);
        if (found.binds().isEmpty()) {
            return Component.literal("[BanHammer] Held item has no binds.").withStyle(ChatFormatting.GRAY);
        }
        ItemBinds.Scope scope = found.source() == ItemBinds.Source.ITEM && ItemBinds.canChangeHeld() ? ItemBinds.Scope.ITEM
                : found.source() == ItemBinds.Source.ID ? ItemBinds.Scope.ID
                : found.source() != ItemBinds.Source.TYPE && ItemBinds.nameOf(held) != null ? ItemBinds.Scope.NAME : ItemBinds.Scope.TYPE;
        String what = describe(held, scope);
        ItemBinds.Saved saved = ItemBinds.save(mc.player, held, scope, java.util.List.of(), null);
        if (!saved.ok()) return saveFailed(saved);
        if (!saved.message().equals("Saved")) return Component.literal("[BanHammer] " + saved.message()).withStyle(ChatFormatting.YELLOW);
        return Component.literal("[BanHammer] Removed the binds of " + what).withStyle(ChatFormatting.YELLOW);
    }

    private static void notifyOverlay(Minecraft mc, String text, ChatFormatting color) {
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.literal(text).withStyle(color));
        }
    }
}
