package tfmadminpanel.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import tfmadminpanel.AdminPresets;
import tfmadminpanel.ChatPrefill;
import tfmadminpanel.IntelStore;
import tfmadminpanel.SmartPhLookup;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Injects clean "Copy / Utils" and "TFM" submenus into ChatPatches' right-click ContextMenu.
 */
@Pseudo
@Mixin(targets = "obro1961.chatpatches.gui.ContextMenu", remap = false)
public abstract class ChatPatchesContextMenuMixin {
    @Shadow(remap = false)
    @Final
    private GameProfile messageSender;

    @Shadow(remap = false)
    @Final
    private GuiMessage selectedLine;

    @Shadow(remap = false)
    @Final
    private ChatScreen screen;

    @Shadow(remap = false)
    private void registerProxyButton(Component name, Component defaultChild, Object icon) {
    }

    @Shadow(remap = false)
    private void registerButton(Component name, int column, Object icon, Supplier<Component> hover, Button.OnPress onPress) {
    }

    @Inject(
            method = "init(Ljava/util/function/Consumer;)V",
            at = @At(value = "INVOKE", target = "Lobro1961/chatpatches/gui/ContextMenu$Grid;updateButtonMetadata()V", remap = false),
            remap = false
    )
    private void tfm$addContextMenuActions(Consumer<AbstractButton> adder, CallbackInfo ci) {
        String rawLine = selectedLine != null ? selectedLine.content().getString() : "";
        String cleanLine = IntelStore.stripNoise(rawLine).trim();
        List<String> lineIps = IntelStore.extractAllIpsFromLine(rawLine);
        String lineIp = lineIps.isEmpty() ? null : lineIps.getFirst();
        String lineUuid = IntelStore.extractUuidFromLine(rawLine);
        String lineCmd = IntelStore.extractCommandFromLine(rawLine);
        String lineCoords = IntelStore.extractCoordsFromLine(rawLine);
        String lineUrl = IntelStore.extractUrlFromLine(rawLine);

        String target = tfm$resolveTarget(rawLine, lineIp, lineUuid);
        String cachedIp = lineIp != null ? lineIp : (target != null ? IntelStore.ipFor(target) : null);
        if (cachedIp != null && cachedIp.isEmpty()) cachedIp = null;
        String uuid = lineUuid != null ? lineUuid : (target != null ? IntelStore.uuidFor(target) : null);
        if (uuid != null && uuid.isEmpty()) uuid = null;

        // 1) Chat UI Copy / Utils submenu (default click strictly matches what is ON the clicked line!)
        if (!cleanLine.isEmpty()) {
            Component utilsLabel = Component.literal("Copy / Utils").withStyle(ChatFormatting.AQUA);
            Component defaultUtil;
            if (lineIp != null) {
                defaultUtil = Component.literal("Copy IP (" + lineIp + ")");
            } else if (lineUuid != null) {
                defaultUtil = Component.literal("Copy UUID (" + lineUuid.substring(0, 8) + "...)");
            } else if (lineCoords != null) {
                defaultUtil = Component.literal("Copy Coords (" + lineCoords + ")");
            } else if (lineCmd != null) {
                defaultUtil = Component.literal("Copy Cmd");
            } else if (lineUrl != null) {
                defaultUtil = Component.literal("Copy URL");
            } else if (target != null && !target.isBlank() && !IntelStore.isValidIpOrWildcard(target)) {
                defaultUtil = Component.literal("Copy User (" + target + ")");
            } else {
                defaultUtil = Component.literal("Copy Clean Line");
            }
            registerProxyButton(utilsLabel, defaultUtil, Items.WRITABLE_BOOK);

            // Copy every IP found directly on this line (handles multi-IP /ips outputs!)
            for (String ipItem : lineIps) {
                final String fIp = ipItem;
                registerButton(Component.literal("Copy IP (" + fIp + ")"), 1, Items.NAME_TAG,
                        () -> Component.literal("Copy clean IP: " + fIp),
                        b -> tfm$copy(fIp, "IP"));
            }
            // If no IP was on this line, still offer cached IP if known for the player
            if (lineIps.isEmpty() && cachedIp != null) {
                final String fIp = cachedIp;
                registerButton(Component.literal("Copy IP (" + fIp + ")"), 1, Items.NAME_TAG,
                        () -> Component.literal("Copy cached IP for " + target + ": " + fIp),
                        b -> tfm$copy(fIp, "IP"));
            }
            if (cachedIp != null) {
                String r24 = AdminPresets.toRange24(cachedIp);
                String r16 = AdminPresets.toRange16(cachedIp);
                registerButton(Component.literal("Copy /24 (" + r24 + ")"), 1, Items.IRON_BARS,
                        () -> Component.literal("Copy /24 range: " + r24),
                        b -> tfm$copy(r24, "/24 range"));
                registerButton(Component.literal("Copy /16 (" + r16 + ")"), 1, Items.BARRIER,
                        () -> Component.literal("Copy /16 range: " + r16),
                        b -> tfm$copy(r16, "/16 range"));
            }
            if (uuid != null) {
                final String fUuid = uuid;
                registerButton(Component.literal("Copy UUID (" + fUuid.substring(0, 8) + "...)"), 1, Items.PAPER,
                        () -> Component.literal("Copy full UUID: " + fUuid),
                        b -> tfm$copy(fUuid, "UUID"));
            }
            if (target != null && !target.isBlank() && !IntelStore.isValidIpOrWildcard(target)) {
                final String fUser = target;
                registerButton(Component.literal("Copy User (" + fUser + ")"), 1, Items.PLAYER_HEAD,
                        () -> Component.literal("Copy username: " + fUser),
                        b -> tfm$copy(fUser, "Username"));
            }
            if (lineCmd != null) {
                final String fCmd = lineCmd;
                registerButton(Component.literal("Copy Cmd"), 1, Items.COMMAND_BLOCK,
                        () -> Component.literal("Copy command: " + fCmd),
                        b -> tfm$copy(fCmd, "Command"));
                registerButton(Component.literal("Fill Cmd"), 1, Items.REPEATING_COMMAND_BLOCK,
                        () -> Component.literal("Prefill chat with: " + fCmd),
                        b -> ChatPrefill.prefill(Minecraft.getInstance(), fCmd.startsWith("/") ? fCmd.substring(1) : fCmd));
            }
            if (lineCoords != null) {
                final String fCoords = lineCoords;
                registerButton(Component.literal("Copy Coords (" + fCoords + ")"), 1, Items.COMPASS,
                        () -> Component.literal("Copy coordinates: " + fCoords),
                        b -> tfm$copy(fCoords, "Coords"));
                registerButton(Component.literal("TP " + fCoords), 1, Items.ENDER_PEARL,
                        () -> Component.literal("Run /tp " + fCoords),
                        b -> {
                            Minecraft mc = Minecraft.getInstance();
                            if (mc.getConnection() != null) mc.getConnection().sendCommand("tp " + fCoords);
                        });
            }
            if (lineUrl != null) {
                final String fUrl = lineUrl;
                registerButton(Component.literal("Copy URL"), 1, Items.MAP,
                        () -> Component.literal("Copy URL: " + fUrl),
                        b -> tfm$copy(fUrl, "URL"));
            }
            registerButton(Component.literal("Copy Clean Line"), 1, Items.FEATHER,
                    () -> Component.literal("Copy clean text (no icons/colors)"),
                    b -> tfm$copy(cleanLine, "Line"));
        }

        if (target == null || target.isBlank()) return;

        // 2) TFM Smart Lookups (no ban prefill clutter!)
        Component proxyLabel = Component.literal("TFM: " + target).withStyle(ChatFormatting.GOLD);
        Component defaultChild = Component.literal("Smart PH (User+IPs)");
        registerProxyButton(proxyLabel, defaultChild, Items.NETHER_STAR);

        registerButton(defaultChild, 1, Items.ENCHANTED_BOOK,
                () -> Component.literal("Auto-run /ph on " + target + " + ALL IPs via /ips (online) or /seen (offline)"),
                b -> SmartPhLookup.run(target));

        registerButton(Component.literal("Smart Alts (User+IPs)"), 1, Items.PLAYER_HEAD,
                () -> Component.literal("Auto-run /alts on " + target + " + ALL IPs via /ips (online) or /seen (offline)"),
                b -> SmartPhLookup.runAlts(target));

        registerButton(Component.literal("Smart /seen <IPs>"), 1, Items.SPYGLASS,
                () -> Component.literal("Resolve ALL IPs of " + target + " (/ips or /seen) and run /seen <ip> on each"),
                b -> SmartPhLookup.runSeenIp(target));

        registerButton(Component.literal("Set Target"), 1, Items.COMPASS,
                () -> Component.literal("Set TFM dock target to " + target),
                b -> AdminPresets.targetPlayer = target);

        // 3) Dangerous / Bot-Raid instant actions (separate red submenu; default click only sets target so misclicks never ban!)
        if (!IntelStore.isValidIpOrWildcard(target)) {
            Component dangerLabel = Component.literal("Danger: " + target).withStyle(ChatFormatting.RED);
            Component safeDefault = Component.literal("Select action ->").withStyle(ChatFormatting.GRAY);
            registerProxyButton(dangerLabel, safeDefault, Items.TNT);

            registerButton(safeDefault, 1, Items.SHIELD,
                    () -> Component.literal("Pick a red action below (prevents accidental misclick bans)"),
                    b -> AdminPresets.targetPlayer = target);

            registerButton(Component.literal("/gtfo -s (24h Silent)").withStyle(ChatFormatting.RED), 1, Items.REDSTONE_BLOCK,
                    () -> Component.literal("RUN IMMEDIATELY: /gtfo -s " + target + " (24h silent ban + rollback)"),
                    b -> tfm$runNow("gtfo -s " + target));

            registerButton(Component.literal("/tban -rb 24h").withStyle(ChatFormatting.RED), 1, Items.CLOCK,
                    () -> Component.literal("RUN IMMEDIATELY: /tban -rb " + target + " 24h"),
                    b -> tfm$runNow("tban -rb " + target + " 24h"));

            registerButton(Component.literal("/tban -rb 5m (Grief)").withStyle(ChatFormatting.GOLD), 1, Items.IRON_AXE,
                    () -> Component.literal("RUN IMMEDIATELY: /tban -rb " + target + " griefing"),
                    b -> tfm$runNow("tban -rb " + target + " griefing"));

            registerButton(Component.literal("/smite " + target).withStyle(ChatFormatting.YELLOW), 1, Items.TRIDENT,
                    () -> Component.literal("RUN IMMEDIATELY: /smite " + target),
                    b -> tfm$runNow("smite " + target));

            if (cachedIp != null) {
                String r24 = AdminPresets.toRange24(cachedIp);
                registerButton(Component.literal("Fill /banip " + r24).withStyle(ChatFormatting.RED), 1, Items.BARRIER,
                        () -> Component.literal("Prefill (safe): /banip " + r24 + " bot raid"),
                        b -> ChatPrefill.prefill(Minecraft.getInstance(), "banip " + r24 + " bot raid"));
            }
        }
    }

    @Unique
    private static void tfm$runNow(String cmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            mc.getConnection().sendCommand(cmd);
        }
    }

    @Unique
    private String tfm$resolveTarget(String rawLine, String ip, String uuid) {
        if (messageSender != null && messageSender.name() != null && !messageSender.name().isBlank()) {
            return messageSender.name();
        }
        if (selectedLine != null && selectedLine.content() != null) {
            String fromComp = IntelStore.extractPlayerFromComponent(selectedLine.content());
            if (fromComp != null && !fromComp.isBlank()) return fromComp;
        }
        String extracted = IntelStore.extractPlayerFromLine(rawLine);
        if (extracted != null && !extracted.isBlank()) return extracted;
        if (ip != null && !ip.isBlank()) {
            String owner = IntelStore.playerForIp(ip);
            if (!owner.isBlank()) return owner;
        }
        if (uuid != null && !uuid.isBlank()) {
            String owner = IntelStore.playerForUuid(uuid);
            if (!owner.isBlank()) return owner;
        }
        return ip;
    }

    @Unique
    private static void tfm$copy(String text, String label) {
        Minecraft mc = Minecraft.getInstance();
        mc.keyboardHandler.setClipboard(text);
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.literal("Copied " + label + ": " + text).withStyle(ChatFormatting.AQUA));
        }
    }
}
