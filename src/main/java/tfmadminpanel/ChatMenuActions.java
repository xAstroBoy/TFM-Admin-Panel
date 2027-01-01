package tfmadminpanel;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** The game side of {@link ChatMenu}: reads the clicked chat line and does what was picked. */
public final class ChatMenuActions {
    private static final Pattern JOIN_LEAVE = Pattern.compile("\\b(?:joined|left) the game\\b");

    private final Component content;
    private final ChatMenu.Line line;
    private final SignBookSpyStore.@Nullable Entry spy;

    /**
     * @param sender   who the menu says wrote the line, or empty if it doesn't know
     * @param hasReply if the menu has its own way to message that player
     */
    public ChatMenuActions(Component content, String sender, boolean hasReply) {
        this.content = content;
        this.spy = spy(content);

        String raw = content.getString();
        List<String> ips = IntelStore.extractAllIpsFromLine(raw);
        String lineUuid = Objects.requireNonNullElse(IntelStore.extractUuidFromLine(raw), "");
        CreativeKillCheck.KillInfo kill = CreativeKillCheck.extractKill(content, raw);
        String target = Objects.requireNonNullElse(target(raw, sender, kill, ips, lineUuid), "");
        String player = IntelStore.isValidIpOrWildcard(target) ? "" : target;

        String ip = !ips.isEmpty() ? ips.getFirst() : player.isEmpty() ? "" : IntelStore.ipFor(player);
        String uuid = !lineUuid.isEmpty() || player.isEmpty() ? lineUuid : Objects.requireNonNullElse(IntelStore.uuidFor(player), "");
        String coords = Objects.requireNonNullElse(IntelStore.extractCoordsFromLine(raw), "");
        ChatCoordTp.Place place = ChatCoordTp.place(IntelStore.stripNoise(raw));
        if (coords.isEmpty() && place != null) coords = place.coords();
        Set<String> labels = new HashSet<>();
        List<ChatMenu.Reason> reasons = AdminPresets.SMITE_REASONS.stream()
                .filter(reason -> labels.add(reason.shortLabel()))
                .map(reason -> new ChatMenu.Reason(reason.shortLabel(), reason.reasonText()))
                .toList();

        this.line = new ChatMenu.Line(IntelStore.stripNoise(raw).trim(), player, info(player) != null, uuid, ips, ip,
                coords, coords.isEmpty() ? "" : place != null && place.coords().equals(coords) ? place.command() : "/tppos " + coords,
                Objects.requireNonNullElse(IntelStore.extractCommandFromLine(raw), ""),
                JOIN_LEAVE.matcher(raw).find(), kill != null,
                spy == null ? "" : spy.kind == SignBookSpyStore.Kind.SIGN ? "Sign" : "Book",
                spy == null ? List.of() : spy.actions.stream().map(SignBookSpyStore.ServerAction::label).toList(),
                spy != null && spy.where != null,
                PunishmentLog.smites(player), PunishmentLog.LIMIT, PunishmentLog.summary(player), PunishmentLog.counted(player),
                sender.isBlank(), hasReply, ChatTranslator.canTranslate(content), AdminPresets.coTime, reasons);
    }

    public ChatMenu.Menu menu() {
        return ChatMenu.build(line);
    }

    /** Who the line is about: the killer of a kill line, else the name on it, else whoever is known by its address. */
    private @Nullable String target(String raw, String sender, CreativeKillCheck.@Nullable KillInfo kill, List<String> ips, String uuid) {
        if (kill != null) return IntelStore.cleanTarget(kill.killer());
        String named = IntelStore.extractPlayerFromComponent(content);
        if (named == null || named.isBlank()) named = IntelStore.cleanTarget(sender);
        if (named == null || named.isBlank()) named = IntelStore.extractPlayerFromLine(raw);
        if ((named == null || named.isBlank()) && !ips.isEmpty()) named = IntelStore.playerForIp(ips.getFirst());
        if ((named == null || named.isBlank()) && !uuid.isEmpty()) named = IntelStore.playerForUuid(uuid);
        return named == null || named.isBlank() ? null : IntelStore.cleanTarget(named);
    }

    private static SignBookSpyStore.@Nullable Entry spy(Component part) {
        ClickEvent click = part.getStyle().getClickEvent();
        SignBookSpyStore.Entry found = click == null ? null : SignBookSpyStore.find(click);
        for (Component sibling : part.getSiblings()) {
            if (found != null) break;
            found = spy(sibling);
        }
        return found;
    }

    private static @Nullable PlayerInfo info(String player) {
        Minecraft mc = Minecraft.getInstance();
        return player.isEmpty() || mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(player);
    }

    public static Component label(String text, ChatMenu.Tone tone) {
        return Component.literal(text).withStyle(switch (tone) {
            case PLAIN -> ChatFormatting.WHITE;
            case GOOD -> ChatFormatting.GREEN;
            case MILD -> ChatFormatting.YELLOW;
            case STRONG -> ChatFormatting.GOLD;
            case SEVERE -> ChatFormatting.RED;
        });
    }

    /** The item of this id, or for {@link ChatMenu#HEAD} the player's own face if the game has it. */
    public Object icon(String id) {
        PlayerInfo info = id.equals(ChatMenu.HEAD) ? info(line.player()) : null;
        if (info != null) return info.getSkin();
        return BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(id)).orElse(Items.PAPER);
    }

    /**
     * The tooltip of a button. ChatPatches also copies what this gives on every click,
     * so only text that is meant to be copied is given more than once.
     */
    public static @Nullable Supplier<Component> tooltip(ChatMenu.@Nullable Action action, @Nullable String hover) {
        if (hover == null) return null;
        if (action != null && action.kind() == ChatMenu.Kind.COPY) return () -> Component.literal(hover);
        boolean[] shown = {false};
        return () -> {
            if (shown[0]) return Component.empty();
            shown[0] = true;
            MutableComponent out = Component.empty();
            String[] lines = hover.split("\n");
            for (int i = 0; i < lines.length; i++) {
                out.append(Component.literal((i == 0 ? "" : "\n") + lines[i]).withStyle(i == 0 ? ChatFormatting.WHITE : ChatFormatting.GRAY));
            }
            return out;
        };
    }

    public void press(ChatMenu.@Nullable Action action) {
        if (action == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (!line.player().isEmpty()) AdminPresets.targetPlayer = line.player();
        switch (action.kind()) {
            case RUN -> send(action.text());
            case FILL -> ChatPrefill.prefillLiteral(mc, action.text());
            case ASK -> {
                if (mc.hasShiftDown()) send(action.text());
                else ChatPrefill.prefillLiteral(mc, action.text());
            }
            case COPY -> {
                // ChatPatches copies the tooltip, which is the text.
            }
            case DO -> act(mc, action.text());
        }
    }

    private void act(Minecraft mc, String name) {
        String p = line.player();
        switch (name) {
            case "translate" -> ChatTranslator.show(content);
            case "history" -> SmartPhLookup.run(p);
            case "alts" -> SmartPhLookup.runAlts(p);
            case "killcheck" -> CreativeKillCheck.check(p);
            case "ipinfo" -> {
                if (p.isEmpty()) IpLookupService.lookupIp(line.ip());
                else IpLookupService.lookupPlayerOrIp(p);
            }
            case "ippage" -> IpLookupService.openIpLocation(line.ip());
            case "spectate" -> {
                send("/gmsp");
                send("/tpo " + p);
            }
            case "forget" -> PunishmentLog.forgetSmite(p);
            case "clear" -> PunishmentLog.clear(p);
            case "sharecoins" -> CoinShare.start(p);
            case "confiscate" -> Confiscate.start(p);
            case "confiscatewin" -> CoinGrab.win(line.clean(), false);
            case "sharewin" -> CoinGrab.win(line.clean(), true);
            case "undo" -> BanUndo.undo(mc, null);
            case "tellraw" -> copyTellraw(mc, false);
            case "tellrawfull" -> copyTellraw(mc, true);
            case "spygo" -> {
                if (spy != null) RemoteSign.travel(spy);
            }
            default -> {
                if (spy != null && name.startsWith("spy")) SignBookViews.open(spy, spy.actions.get(Integer.parseInt(name.substring(3))));
            }
        }
    }

    private static void send(String command) {
        AdminPresets.enqueue(command.substring(1).strip());
    }

    private void copyTellraw(Minecraft mc, boolean keepEvents) {
        String selector = mc.hasShiftDown() && !line.player().isEmpty() ? line.player() : "@a";
        mc.keyboardHandler.setClipboard("/tellraw " + selector + " " + json(mc, keepEvents));
        if (mc.player != null) {
            mc.player.sendOverlayMessage(Component.literal("Copied /tellraw " + selector).withStyle(ChatFormatting.AQUA));
        }
    }

    private JsonElement json(Minecraft mc, boolean keepEvents) {
        DynamicOps<JsonElement> ops = mc.level == null ? JsonOps.INSTANCE : mc.level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        JsonElement encoded = ComponentSerialization.CODEC.encodeStart(ops, content).result().orElse(null);
        if (encoded == null) {
            JsonObject plain = new JsonObject();
            plain.addProperty("text", content.getString());
            return plain;
        }
        return keepEvents ? encoded : withoutExtras(encoded.deepCopy());
    }

    /** Takes out the bulky hover and click parts and ChatPatches' head icons. Colours and formatting stay. */
    private static JsonElement withoutExtras(JsonElement element) {
        if (element instanceof JsonObject object) {
            for (String key : List.of("hover_event", "hoverEvent", "click_event", "clickEvent", "insertion")) object.remove(key);
            if (object.has("player") || object.has("sprite")) {
                object.remove("player");
                object.remove("sprite");
                if (!object.has("text") && !object.has("translate") && !object.has("extra")) object.addProperty("text", "");
            }
            if (object.get("extra") instanceof JsonArray parts) {
                JsonArray kept = new JsonArray();
                for (JsonElement part : parts) {
                    JsonElement clean = withoutExtras(part);
                    // A head icon leaves an empty text behind.
                    boolean empty = clean instanceof JsonObject o && o.size() == 1 && o.has("text")
                            && o.get("text").isJsonPrimitive() && o.get("text").getAsString().isEmpty();
                    if (!empty) kept.add(clean);
                }
                if (kept.isEmpty()) object.remove("extra");
                else object.add("extra", kept);
            }
        } else if (element instanceof JsonArray array) {
            for (int i = 0; i < array.size(); i++) array.set(i, withoutExtras(array.get(i)));
        }
        return element;
    }
}
