package tfmadminpanel.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.serialization.JsonOps;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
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
import tfmadminpanel.CreativeKillCheck;
import tfmadminpanel.IntelStore;
import tfmadminpanel.IpLookupService;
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
    private void registerActionButton(Component name, Object icon, Button.OnPress onPress) {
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

        // 0) Direct 1-click /tpo above Copy / Utils for fast teleporting
        if (target != null && !target.isBlank() && !IntelStore.isValidIpOrWildcard(target)) {
            final String fTpTarget = target;
            registerActionButton(Component.literal("/tpo " + fTpTarget).withStyle(ChatFormatting.GREEN),
                    Items.ENDER_PEARL, b -> tfm$run("tpo " + fTpTarget));
        }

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
                final String fLookupIp = cachedIp;
                String r24 = AdminPresets.toRange24(cachedIp);
                String r16 = AdminPresets.toRange16(cachedIp);
                registerButton(Component.literal("IP Lookup (ISP/Org/VPN)").withStyle(ChatFormatting.AQUA), 1, Items.ENDER_EYE,
                        () -> Component.literal("Lookup " + fLookupIp + " via ip-api + proxycheck (Location, ISP, Org, ASN, VPN/Hosting/Risk)"),
                        b -> IpLookupService.lookupIp(fLookupIp));
                registerButton(Component.literal("Open IPLocation.net").withStyle(ChatFormatting.AQUA), 1, Items.MAP,
                        () -> Component.literal("Open https://www.iplocation.net/ip-lookup?query=" + fLookupIp),
                        b -> IpLookupService.openIpLocation(fLookupIp));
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
                registerButton(Component.literal("Fill /tp " + fCoords), 1, Items.ENDER_PEARL,
                        () -> Component.literal("Prefill /tp " + fCoords),
                        b -> ChatPrefill.prefill(Minecraft.getInstance(), "tp " + fCoords));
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

            if (selectedLine != null && selectedLine.content() != null) {
                final Component fContent = selectedLine.content();
                final String fTellTarget = (target != null && !target.isBlank() && !IntelStore.isValidIpOrWildcard(target)) ? target : "@a";
                registerButton(Component.literal("Copy /tellraw @a (Colors)").withStyle(ChatFormatting.LIGHT_PURPLE), 1, Items.COMMAND_BLOCK,
                        () -> Component.literal("Copy /tellraw @a <json> with all colors & formatting (strips hovers/heads)"),
                        b -> tfm$copy(tfm$buildTellraw("@a", fContent, false), "/tellraw @a"));
                if (!"@a".equals(fTellTarget)) {
                    registerButton(Component.literal("Copy /tellraw " + fTellTarget + " (Colors)").withStyle(ChatFormatting.LIGHT_PURPLE), 1, Items.WRITABLE_BOOK,
                            () -> Component.literal("Copy /tellraw " + fTellTarget + " <json> with all colors & formatting"),
                            b -> tfm$copy(tfm$buildTellraw(fTellTarget, fContent, false), "/tellraw " + fTellTarget));
                }
                registerButton(Component.literal("Copy /tellraw @a (Full JSON)").withStyle(ChatFormatting.DARK_PURPLE), 1, Items.REPEATING_COMMAND_BLOCK,
                        () -> Component.literal("Copy full /tellraw @a <json> including hover/click events (for Command Blocks)"),
                        b -> tfm$copy(tfm$buildTellraw("@a", fContent, true), "/tellraw Full JSON"));
            }
        }

        if (target == null || target.isBlank()) return;

        // 2) TFM Smart Lookups (no ban prefill clutter!)
        boolean isKillLine = CreativeKillCheck.extractKill(selectedLine != null ? selectedLine.content() : null, rawLine) != null;
        Component proxyLabel = Component.literal("TFM: " + target).withStyle(ChatFormatting.GOLD);
        Component smartPhLabel = Component.literal("Smart PH (User+IPs)");
        Component ckLabel = Component.literal("Check Creative Kill (/whois)");
        Component defaultChild = isKillLine ? ckLabel : smartPhLabel;
        registerProxyButton(proxyLabel, defaultChild, Items.NETHER_STAR);

        registerButton(ckLabel, 1, Items.GOLDEN_SWORD,
                () -> Component.literal("Run /whois " + target + " and flag Creative/God-mode killing"),
                b -> CreativeKillCheck.check(target));

        registerButton(smartPhLabel, 1, Items.ENCHANTED_BOOK,
                () -> Component.literal("Auto-run /ph on " + target + " + ALL IPs via /ips (online) or /seen (offline)"),
                b -> SmartPhLookup.run(target));

        registerButton(Component.literal("Smart Alts (User+IPs)"), 1, Items.PLAYER_HEAD,
                () -> Component.literal("Auto-run /alts on " + target + " + ALL IPs via /ips (online) or /seen (offline)"),
                b -> SmartPhLookup.runAlts(target));

        registerButton(Component.literal("Smart /seen <IPs>"), 1, Items.SPYGLASS,
                () -> Component.literal("Resolve ALL IPs of " + target + " (/ips or /seen) and run /seen <ip> on each"),
                b -> SmartPhLookup.runSeenIp(target));

        registerButton(Component.literal("IP Lookup (ISP/Org/VPN)").withStyle(ChatFormatting.AQUA), 1, Items.ENDER_EYE,
                () -> Component.literal("Resolve IP(s) for " + target + " and show Location, ISP, Org, ASN, VPN/Hosting/Risk"),
                b -> IpLookupService.lookupPlayerOrIp(target));

        if (!IntelStore.isValidIpOrWildcard(target)) {
            registerButton(Component.literal("TP (/tpo)"), 1, Items.ENDER_PEARL,
                    () -> Component.literal("Teleport to " + target + " (/tpo " + target + ")"),
                    b -> tfm$run("tpo " + target));

            registerButton(Component.literal("InvSee (/openinv)"), 1, Items.CHEST,
                    () -> Component.literal("Open " + target + "'s inventory (/openinv " + target + ")"),
                    b -> tfm$run("openinv " + target));

            registerButton(Component.literal("EnderSee (/openender)"), 1, Items.ENDER_CHEST,
                    () -> Component.literal("Open " + target + "'s ender chest (/openender " + target + ")"),
                    b -> tfm$run("openender " + target));

            registerButton(Component.literal("Force Msg (/warn)"), 1, Items.BELL,
                    () -> Component.literal("Prefill /warn " + target + " (bypasses /ignore)"),
                    b -> tfm$prefill(target, "warn " + target + " "));

            registerButton(Component.literal("Force Title (/title)"), 1, Items.NAME_TAG,
                    () -> Component.literal("Prefill on-screen /minecraft:title to " + target + " (bypasses /ignore)"),
                    b -> tfm$prefill(target, "minecraft:title " + target + " title {\"text\":\"\",\"color\":\"red\"}"));

            registerButton(Component.literal("Unignore Me (/gcmd)"), 1, Items.COMMAND_BLOCK,
                    () -> Component.literal("Prefill /gcmd " + target + " ignore {self}"),
                    b -> tfm$prefill(target, "gcmd " + target + " ignore {self}"));
        }

        registerButton(Component.literal("Set Target"), 1, Items.COMPASS,
                () -> Component.literal("Set TFM dock target to " + target),
                b -> AdminPresets.targetPlayer = target);

        // 3) /noob time-choice dropdown (compact, ALWAYS prefill chat — NEVER autosend!)
        boolean targetIsIp = IntelStore.isValidIpOrWildcard(target);
        if (!targetIsIp) {
            Component noobLabel = Component.literal("Noob: " + target).withStyle(ChatFormatting.GOLD);
            Component noobDefault = Component.literal("Select time ->").withStyle(ChatFormatting.GRAY);
            registerProxyButton(noobLabel, noobDefault, Items.CLOCK);

            registerButton(noobDefault, 1, Items.SHIELD,
                    () -> Component.literal("Pick a duration to prefill /noob -rb " + target + " <time> (never autosends)"),
                    b -> AdminPresets.targetPlayer = target);

            registerButton(Component.literal("/noob -rb (Default Banish)").withStyle(ChatFormatting.GOLD), 1, Items.WOODEN_SWORD,
                    () -> Component.literal("Prefill chat: /noob -rb " + target + " (server default duration + rollback)"),
                    b -> tfm$prefill(target, "noob -rb " + target + " "));
            for (String dur : List.of("30m", "1h", "6h", "24h")) {
                final String fDur = dur;
                registerButton(Component.literal("/noob -rb " + fDur + " (Banish)").withStyle(ChatFormatting.GOLD), 1, Items.CLOCK,
                        () -> Component.literal("Prefill chat: /noob -rb " + target + " " + fDur + " (banish + rollback)"),
                        b -> tfm$prefill(target, "noob -rb " + target + " " + fDur + " "));
            }
            registerButton(Component.literal("/noob -rb -b (Default KickBan)").withStyle(ChatFormatting.RED), 1, Items.IRON_SWORD,
                    () -> Component.literal("Prefill chat: /noob -rb -b " + target + " (kick-ban without banish, server default + rollback)"),
                    b -> tfm$prefill(target, "noob -rb -b " + target + " "));
            for (String dur : List.of("30m", "1h", "6h", "24h")) {
                final String fDur = dur;
                registerButton(Component.literal("/noob -rb -b " + fDur + " (KickBan)").withStyle(ChatFormatting.RED), 1, Items.IRON_SWORD,
                        () -> Component.literal("Prefill chat: /noob -rb -b " + target + " " + fDur + " (kick-ban without banish + rollback)"),
                        b -> tfm$prefill(target, "noob -rb -b " + target + " " + fDur + " "));
            }
            registerButton(Component.literal("/noob -b (KickBan, no RB)").withStyle(ChatFormatting.RED), 1, Items.STONE_SWORD,
                    () -> Component.literal("Prefill chat: /noob -b " + target + " (kick-ban without banish, no rollback)"),
                    b -> tfm$prefill(target, "noob -b " + target + " "));
        }

        // 4) Danger (Fill): ALWAYS prefill chat so you can type a reason — NEVER autosend!
        {
            Component dangerLabel = Component.literal("Danger: " + target).withStyle(ChatFormatting.RED);
            Component safeDefault = Component.literal("Select preset ->").withStyle(ChatFormatting.GRAY);
            registerProxyButton(dangerLabel, safeDefault, Items.TNT);

            registerButton(safeDefault, 1, Items.SHIELD,
                    () -> Component.literal("All presets only paste into chat (never autosend)"),
                    b -> AdminPresets.targetPlayer = target);

            if (!targetIsIp) {
                registerButton(Component.literal("Fill /gtfo").withStyle(ChatFormatting.RED), 1, Items.REDSTONE_BLOCK,
                        () -> Component.literal("Prefill chat: /gtfo " + target + " (public ban + rollback)"),
                        b -> tfm$prefill(target, "gtfo " + target + " "));

                registerButton(Component.literal("Fill /gtfo -nrb").withStyle(ChatFormatting.RED), 1, Items.REDSTONE,
                        () -> Component.literal("Prefill chat: /gtfo -nrb " + target + " (public ban, no rollback)"),
                        b -> tfm$prefill(target, "gtfo -nrb " + target + " "));

                registerButton(Component.literal("Fill /gtfo -s").withStyle(ChatFormatting.DARK_RED), 1, Items.REDSTONE_TORCH,
                        () -> Component.literal("Prefill chat: /gtfo -s " + target + " (silent/shadow ban)"),
                        b -> tfm$prefill(target, "gtfo -s " + target + " "));

                registerButton(Component.literal("Fill /noob -rb (Banish)").withStyle(ChatFormatting.GOLD), 1, Items.WOODEN_SWORD,
                        () -> Component.literal("Prefill chat: /noob -rb " + target + " (banish + rollback)"),
                        b -> tfm$prefill(target, "noob -rb " + target + " "));

                registerButton(Component.literal("Fill /noob -rb -b (KickBan)").withStyle(ChatFormatting.RED), 1, Items.IRON_SWORD,
                        () -> Component.literal("Prefill chat: /noob -rb -b " + target + " (server kick-ban without banish + rollback)"),
                        b -> tfm$prefill(target, "noob -rb -b " + target + " "));

                registerButton(Component.literal("Fill /noob -b (KickBan, no RB)").withStyle(ChatFormatting.RED), 1, Items.STONE_SWORD,
                        () -> Component.literal("Prefill chat: /noob -b " + target + " (server kick-ban without banish, no rollback)"),
                        b -> tfm$prefill(target, "noob -b " + target + " "));

                registerButton(Component.literal("Fill /kick " + target).withStyle(ChatFormatting.YELLOW), 1, Items.LEATHER_BOOTS,
                        () -> Component.literal("Prefill chat: /kick " + target + " "),
                        b -> tfm$prefill(target, "kick " + target + " "));

                registerButton(Component.literal("Fill /banip " + target).withStyle(ChatFormatting.RED), 1, Items.BARRIER,
                        () -> Component.literal("Prefill chat: /banip " + target + " (24h IP ban)"),
                        b -> tfm$prefill(target, "banip " + target + " "));

                registerButton(Component.literal("Fill /smite " + target).withStyle(ChatFormatting.YELLOW), 1, Items.TRIDENT,
                        () -> Component.literal("Prefill chat: /smite " + target + " "),
                        b -> tfm$prefill(target, "smite " + target + " "));

                registerButton(Component.literal("Fill /banname").withStyle(ChatFormatting.RED), 1, Items.NAME_TAG,
                        () -> Component.literal("Prefill chat: /banname " + target + " "),
                        b -> tfm$prefill(target, "banname " + target + " "));

                registerButton(Component.literal("Fill /unban").withStyle(ChatFormatting.GREEN), 1, Items.EMERALD,
                        () -> Component.literal("Prefill chat: /unban " + target),
                        b -> tfm$prefill(target, "unban " + target));

                registerButton(Component.literal("Fill /unban -r").withStyle(ChatFormatting.GREEN), 1, Items.EMERALD_BLOCK,
                        () -> Component.literal("Prefill chat: /unban -r " + target + " (unban + restore builds)"),
                        b -> tfm$prefill(target, "unban -r " + target));
            }

            String ipForBan = targetIsIp ? target : cachedIp;
            if (ipForBan != null && !ipForBan.isBlank()) {
                final String fIp = ipForBan;
                String r24 = AdminPresets.toRange24(fIp);
                registerButton(Component.literal("Fill /banip " + fIp).withStyle(ChatFormatting.RED), 1, Items.BARRIER,
                        () -> Component.literal("Prefill chat: /banip " + fIp + " (24h exact IP ban)"),
                        b -> tfm$prefill(fIp, "banip " + fIp + " "));
                if (!r24.isEmpty() && !r24.equals(fIp)) {
                    final String fR24 = r24;
                    registerButton(Component.literal("Fill /banip " + fR24).withStyle(ChatFormatting.RED), 1, Items.IRON_BARS,
                            () -> Component.literal("Prefill chat: /banip " + fR24 + " (24h /24 range ban)"),
                            b -> tfm$prefill(fR24, "banip " + fR24 + " "));
                }
                registerButton(Component.literal("Fill /permban ip " + fIp).withStyle(ChatFormatting.DARK_RED), 1, Items.BEDROCK,
                        () -> Component.literal("Prefill chat: /permban ip " + fIp + " (permanent IP ban)"),
                        b -> tfm$prefill(fIp, "permban ip " + fIp + " "));
                registerButton(Component.literal("Fill /unbanip " + fIp).withStyle(ChatFormatting.GREEN), 1, Items.EMERALD,
                        () -> Component.literal("Prefill chat: /unbanip " + fIp),
                        b -> tfm$prefill(fIp, "unbanip " + fIp));
            }
        }

        // 5) Danger (Auto): 1-click INSTANT execution (safe default so clicking parent row never fires!)
        {
            Component autoLabel = Component.literal("Danger Auto: " + target).withStyle(ChatFormatting.DARK_RED);
            Component autoSafeDefault = Component.literal("Select auto action ->").withStyle(ChatFormatting.GRAY);
            registerProxyButton(autoLabel, autoSafeDefault, Items.TNT_MINECART);

            registerButton(autoSafeDefault, 1, Items.SHIELD,
                    () -> Component.literal("Hover to pick an INSTANT command (clicking here does nothing)"),
                    b -> AdminPresets.targetPlayer = target);

            if (!targetIsIp) {
                registerButton(Component.literal("RUN /gtfo " + target).withStyle(ChatFormatting.RED), 1, Items.REDSTONE_BLOCK,
                        () -> Component.literal("INSTANTLY run /gtfo " + target + " (public ban + rollback, no -s)"),
                        b -> tfm$run("gtfo " + target));

                registerButton(Component.literal("RUN /gtfo -nrb " + target).withStyle(ChatFormatting.RED), 1, Items.REDSTONE,
                        () -> Component.literal("INSTANTLY run /gtfo -nrb " + target + " (public ban, no rollback)"),
                        b -> tfm$run("gtfo -nrb " + target));

                registerButton(Component.literal("RUN /gtfo -s " + target).withStyle(ChatFormatting.DARK_RED), 1, Items.REDSTONE_TORCH,
                        () -> Component.literal("INSTANTLY run /gtfo -s " + target + " (silent/shadow ban)"),
                        b -> tfm$run("gtfo -s " + target));

                registerButton(Component.literal("RUN /noob -rb " + target).withStyle(ChatFormatting.GOLD), 1, Items.WOODEN_SWORD,
                        () -> Component.literal("INSTANTLY run /noob -rb " + target + " (banish + rollback)"),
                        b -> tfm$run("noob -rb " + target));

                registerButton(Component.literal("RUN /noob -rb -b " + target).withStyle(ChatFormatting.RED), 1, Items.IRON_SWORD,
                        () -> Component.literal("INSTANTLY run /noob -rb -b " + target + " (kick-ban without banish + rollback)"),
                        b -> tfm$run("noob -rb -b " + target));

                registerButton(Component.literal("RUN /noob -b " + target).withStyle(ChatFormatting.RED), 1, Items.STONE_SWORD,
                        () -> Component.literal("INSTANTLY run /noob -b " + target + " (kick-ban without banish, no rollback)"),
                        b -> tfm$run("noob -b " + target));

                registerButton(Component.literal("RUN /kick " + target).withStyle(ChatFormatting.YELLOW), 1, Items.LEATHER_BOOTS,
                        () -> Component.literal("INSTANTLY run /kick " + target),
                        b -> tfm$run("kick " + target));

                registerButton(Component.literal("RUN /banip " + target).withStyle(ChatFormatting.RED), 1, Items.BARRIER,
                        () -> Component.literal("INSTANTLY run /banip " + target + " (24h IP ban)"),
                        b -> tfm$run("banip " + target));

                registerButton(Component.literal("RUN /smite " + target).withStyle(ChatFormatting.YELLOW), 1, Items.TRIDENT,
                        () -> Component.literal("INSTANTLY run /smite " + target),
                        b -> tfm$run("smite " + target));

                registerButton(Component.literal("RUN /banname " + target).withStyle(ChatFormatting.RED), 1, Items.NAME_TAG,
                        () -> Component.literal("INSTANTLY run /banname " + target),
                        b -> tfm$run("banname " + target));

                registerButton(Component.literal("RUN /unban " + target).withStyle(ChatFormatting.GREEN), 1, Items.EMERALD,
                        () -> Component.literal("INSTANTLY run /unban " + target),
                        b -> tfm$run("unban " + target));

                registerButton(Component.literal("RUN /unban -r " + target).withStyle(ChatFormatting.GREEN), 1, Items.EMERALD_BLOCK,
                        () -> Component.literal("INSTANTLY run /unban -r " + target + " (unban + restore builds)"),
                        b -> tfm$run("unban -r " + target));
            }

            String ipForBan = targetIsIp ? target : cachedIp;
            if (ipForBan != null && !ipForBan.isBlank()) {
                final String fIp = ipForBan;
                String r24 = AdminPresets.toRange24(fIp);
                registerButton(Component.literal("RUN /banip " + fIp).withStyle(ChatFormatting.RED), 1, Items.BARRIER,
                        () -> Component.literal("INSTANTLY run /banip " + fIp + " (24h exact IP ban)"),
                        b -> tfm$run("banip " + fIp));
                if (!r24.isEmpty() && !r24.equals(fIp)) {
                    final String fR24 = r24;
                    registerButton(Component.literal("RUN /banip " + fR24).withStyle(ChatFormatting.RED), 1, Items.IRON_BARS,
                            () -> Component.literal("INSTANTLY run /banip " + fR24 + " (24h /24 range ban)"),
                            b -> tfm$run("banip " + fR24));
                }
                registerButton(Component.literal("RUN /permban ip " + fIp).withStyle(ChatFormatting.DARK_RED), 1, Items.BEDROCK,
                        () -> Component.literal("INSTANTLY run /permban ip " + fIp + " (permanent IP ban)"),
                        b -> tfm$run("permban ip " + fIp));
                registerButton(Component.literal("RUN /unbanip " + fIp).withStyle(ChatFormatting.GREEN), 1, Items.EMERALD,
                        () -> Component.literal("INSTANTLY run /unbanip " + fIp),
                        b -> tfm$run("unbanip " + fIp));
            }
        }
    }

    @Unique
    private static String tfm$buildTellraw(String selector, Component content, boolean keepEvents) {
        Minecraft mc = Minecraft.getInstance();
        com.mojang.serialization.DynamicOps<JsonElement> ops = JsonOps.INSTANCE;
        if (mc.level != null) {
            ops = mc.level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        }
        JsonElement encoded = ComponentSerialization.CODEC.encodeStart(ops, content).result().orElse(null);
        if (encoded == null) {
            JsonObject fallback = new JsonObject();
            fallback.addProperty("text", content.getString());
            return "/tellraw " + selector + " " + fallback;
        }
        if (!keepEvents) {
            encoded = tfm$cleanTellrawJson(encoded.deepCopy());
        }
        return "/tellraw " + selector + " " + encoded;
    }

    /** Strips bulky hover/click events & ChatPatches head objects while keeping all colors/RGB/formatting. */
    @Unique
    private static JsonElement tfm$cleanTellrawJson(JsonElement elem) {
        if (elem instanceof JsonObject obj) {
            obj.remove("hover_event");
            obj.remove("hoverEvent");
            obj.remove("click_event");
            obj.remove("clickEvent");
            obj.remove("insertion");
            // Strip ChatPatches player-head icon objects
            if (obj.has("player") || obj.has("sprite")) {
                obj.remove("player");
                obj.remove("sprite");
                if (!obj.has("text") && !obj.has("translate") && !obj.has("extra")) {
                    obj.addProperty("text", "");
                }
            }
            if (obj.get("extra") instanceof JsonArray arr) {
                JsonArray cleaned = new JsonArray();
                for (JsonElement child : arr) {
                    JsonElement c = tfm$cleanTellrawJson(child);
                    // Drop empty placeholder objects left behind by stripped head icons
                    if (c instanceof JsonObject co && co.size() == 1 && co.has("text")
                            && co.get("text").isJsonPrimitive() && co.get("text").getAsString().isEmpty()) {
                        continue;
                    }
                    cleaned.add(c);
                }
                if (cleaned.isEmpty()) {
                    obj.remove("extra");
                } else {
                    obj.add("extra", cleaned);
                }
            }
        } else if (elem instanceof JsonArray arr) {
            for (int i = 0; i < arr.size(); i++) {
                arr.set(i, tfm$cleanTellrawJson(arr.get(i)));
            }
        }
        return elem;
    }

    @Unique
    private static void tfm$prefill(String target, String cmd) {
        AdminPresets.targetPlayer = target;
        ChatPrefill.prefill(Minecraft.getInstance(), cmd);
    }

    @Unique
    private static void tfm$run(String cmd) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() != null) {
            mc.getConnection().sendCommand(cmd);
        }
    }

    @Unique
    private String tfm$resolveTarget(String rawLine, String ip, String uuid) {
        CreativeKillCheck.KillInfo kill = CreativeKillCheck.extractKill(selectedLine != null ? selectedLine.content() : null, rawLine);
        if (kill != null) {
            return IntelStore.cleanTarget(kill.killer());
        }
        if (selectedLine != null && selectedLine.content() != null) {
            String fromComp = IntelStore.extractPlayerFromComponent(selectedLine.content());
            if (fromComp != null && !fromComp.isBlank()) return IntelStore.cleanTarget(fromComp);
        }
        if (messageSender != null && messageSender.name() != null && !messageSender.name().isBlank()) {
            String cleanSender = IntelStore.cleanTarget(messageSender.name());
            if (cleanSender != null && !cleanSender.isBlank()) return cleanSender;
        }
        String extracted = IntelStore.extractPlayerFromLine(rawLine);
        if (extracted != null && !extracted.isBlank()) return IntelStore.cleanTarget(extracted);
        if (ip != null && !ip.isBlank()) {
            String owner = IntelStore.playerForIp(ip);
            if (!owner.isBlank()) return IntelStore.cleanTarget(owner);
        }
        if (uuid != null && !uuid.isBlank()) {
            String owner = IntelStore.playerForUuid(uuid);
            if (!owner.isBlank()) return IntelStore.cleanTarget(owner);
        }
        return IntelStore.cleanTarget(ip);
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
