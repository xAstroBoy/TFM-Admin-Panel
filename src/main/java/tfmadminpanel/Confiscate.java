package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes all of a player's coins. The server has no command for it: "/economy tax" leaves savings alone, so those are moved
 * to checking first. Without the rank for /economy only the wallet can be taken, and it goes to you.
 *
 * <p>The server doesn't load the accounts of players who are offline, so nobody can take from those. They wait in a list,
 * and you get a button once they're back.
 *
 * <p>Commands name the player by UUID. For a name that isn't online the server takes the next best match, which would be
 * someone else's coins.
 */
public final class Confiscate {
    private static final String NUMBER = "(\\d[\\d.,'’\\s\\u00A0\\u202F]*)";
    private static final Pattern ACCOUNTS = Pattern.compile("(\\w{1,16}) has " + NUMBER + " coins in their wallet, " + NUMBER + " in checking, and " + NUMBER + " in savings\\.");
    private static final Pattern NAME = Pattern.compile("\\w{1,16}");
    /** What the buttons in chat run. It never gets to the server, see {@link #click}. */
    private static final String TAKE = "/tfmpanel confiscate ", FORGET = "/tfmpanel forget ", SHARE = "/tfmpanel share ";
    private static final long ANSWER_MS = 10_000;
    private static final int LOOK_TICKS = 40;

    record Accounts(String player, long wallet, long checking, long savings) {
        long total() {
            return wallet + checking + savings;
        }
    }

    /** Whose coins are being counted before the question. */
    private static @Nullable PlayerInfo counting;
    /** If the server refused /economy, so it's about the wallet only. */
    private static boolean walletOnly;
    private static @Nullable Job job;
    private static long until;
    private static int ticks;
    /** Those on the list who are online and were announced. */
    private static final Set<String> ANNOUNCED = new HashSet<>();

    private Confiscate() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if ((job != null || counting != null) && !overlay && message != null) read(message.getString().strip());
        });
    }

    /** Counts the coins and then asks. Someone who's offline goes on the list. */
    public static void start(String target) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !NAME.matcher(target).matches()) {
            say(mc, "Pick a player first", ChatFormatting.RED);
            return;
        }
        if (job != null || counting != null || CoinShare.busy()) {
            say(mc, "Still busy with someone else's coins", ChatFormatting.RED);
            return;
        }
        if (target.equalsIgnoreCase(mc.player.getScoreboardName())) {
            say(mc, "That's you", ChatFormatting.RED);
            return;
        }
        PlayerInfo info = online(mc, target);
        if (info == null) {
            wait(mc, target);
            return;
        }
        counting = info;
        walletOnly = false;
        send("economy info " + info.getProfile().id());
    }

    // ---------------------------------------------------------------- the list of those who are offline

    private static void wait(Minecraft mc, String player) {
        List<String> list = AdminPresets.get().confiscateLater;
        if (list.stream().noneMatch(player::equalsIgnoreCase)) {
            list.add(player);
            AdminPresets.save();
        }
        say(mc, player + " is offline, and the server can't take coins from offline accounts. You get a button when they're back online.", ChatFormatting.YELLOW);
    }

    private static boolean forget(String player) {
        ANNOUNCED.remove(player.toLowerCase(Locale.ROOT));
        boolean was = AdminPresets.get().confiscateLater.removeIf(player::equalsIgnoreCase);
        if (was) AdminPresets.save();
        return was;
    }

    /** Lists who is waiting, each with a way to take them off. */
    public static void showList() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        List<String> list = AdminPresets.get().confiscateLater;
        if (list.isEmpty()) {
            say(mc, "Nobody is waiting to have their coins taken", ChatFormatting.GRAY);
            return;
        }
        say(mc, "Coins to take once they're online:", ChatFormatting.GOLD);
        for (String player : list) {
            MutableComponent line = Component.literal("  " + player).withStyle(ChatFormatting.WHITE);
            if (online(mc, player) != null) line.append(button(" [Confiscate]", TAKE + player, ChatFormatting.RED, "Counts their coins, then asks"));
            mc.player.sendSystemMessage(line.append(button(" [Forget]", FORGET + player, ChatFormatting.GRAY, "Takes " + player + " off the list")));
        }
    }

    private static void look(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        if (server == null || !ExpelGuard.isTotalFreedom(server.ip)) return;
        for (String player : AdminPresets.get().confiscateLater) {
            String key = player.toLowerCase(Locale.ROOT);
            if (online(mc, player) == null) ANNOUNCED.remove(key);
            else if (ANNOUNCED.add(key)) {
                mc.player.sendSystemMessage(Component.literal(player + " is online. Take their coins?").withStyle(ChatFormatting.GOLD)
                        .append(button(" [Confiscate]", TAKE + player, ChatFormatting.RED, "Counts their coins, then asks"))
                        .append(button(" [Forget]", FORGET + player, ChatFormatting.GRAY, "Takes " + player + " off the list")));
            }
        }
    }

    private static Component button(String text, String command, ChatFormatting color, String hover) {
        return Component.literal(text).withStyle(Style.EMPTY.withColor(color).withClickEvent(new ClickEvent.RunCommand(command))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    /** A click in chat. Anyone could hide one in a message, but all it does is ask. False leaves it to the game. */
    public static boolean click(ClickEvent event) {
        if (!(event instanceof ClickEvent.RunCommand run)) return false;
        String command = run.command();
        if (command.startsWith(TAKE)) {
            start(command.substring(TAKE.length()));
            return true;
        }
        if (command.startsWith(SHARE)) {
            String[] parts = command.substring(SHARE.length()).split(" ");
            if (parts.length == 2 && NAME.matcher(parts[1]).matches()) CoinShare.startOwn(CoinShare.amount(parts[0]), parts[1]);
            return true;
        }
        if (!command.startsWith(FORGET)) return false;
        String player = command.substring(FORGET.length());
        if (forget(player)) say(Minecraft.getInstance(), player + " is off the list", ChatFormatting.GRAY);
        return true;
    }

    // ---------------------------------------------------------------- talking to the server

    /** Every client tick: gives up if the server doesn't answer. */
    static void tick(Minecraft mc) {
        if (mc.player == null) {
            job = null;
            counting = null;
            ANNOUNCED.clear();
            return;
        }
        if (++ticks % LOOK_TICKS == 0) look(mc);
        if (job == null && counting == null || System.currentTimeMillis() <= until) return;
        String who = job == null ? counting.getProfile().name() : job.player;
        boolean began = job != null;
        job = null;
        counting = null;
        say(mc, "No answer about the coins of " + who + "." + (began ? " Some may be taken already, look before you try again." : " Nothing was taken."), ChatFormatting.RED);
    }

    static boolean busy() {
        return job != null || counting != null;
    }

    private static void send(String command) {
        until = System.currentTimeMillis() + ANSWER_MS;
        AdminPresets.enqueue(command);
    }

    private static void read(String line) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (job != null) {
            Job now = job;
            String command = now.next(line);
            if (now.result != null) {
                job = null;
                if (now.done) forget(now.player);
                say(mc, now.result, now.done ? ChatFormatting.GREEN : ChatFormatting.RED);
                if (now.taken > 0) {
                    mc.player.sendSystemMessage(Component.literal(String.format(Locale.ROOT, "Give the %,d coins to the others?", now.taken)).withStyle(ChatFormatting.GOLD)
                            .append(button(" [Share]", SHARE + now.taken + " " + now.player, ChatFormatting.GREEN,
                                    "Asks how many, with these filled in.\n" + now.player + " gets none"))
                            // Only for a mistake, so it's quiet and still has to be sent by hand.
                            .append(Component.literal(" [Mistake: give back]").withStyle(Style.EMPTY.withColor(ChatFormatting.DARK_GRAY)
                                    .withClickEvent(new ClickEvent.SuggestCommand("/pay " + now.player + " " + now.taken))
                                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("If it was wrong to take them.\nOnly puts /pay " + now.player + " " + now.taken + " in chat"))))));
                }
            } else if (command != null) {
                send(command);
            }
            return;
        }
        PlayerInfo info = counting;
        if (info == null) return;
        String player = info.getProfile().name();
        if (!walletOnly && refused(line)) {
            walletOnly = true;
            send("wallet " + info.getProfile().id());
            return;
        }
        Accounts found = walletOnly ? wallet(line) : accounts(line);
        if (found == null || !found.player().equalsIgnoreCase(player)) return;
        counting = null;
        if (found.total() == 0) {
            say(mc, player + (walletOnly ? "'s wallet is empty. Only Senior Admins can look into their bank accounts." : " has no coins at all."), ChatFormatting.YELLOW);
            return;
        }
        ask(mc, info, found, walletOnly);
    }

    private static void ask(Minecraft mc, PlayerInfo info, Accounts found, boolean walletOnly) {
        String player = found.player();
        String me = mc.player.getScoreboardName();
        String text = walletOnly
                ? String.format(Locale.ROOT, "%,d coins in the wallet. They go to YOUR wallet, as only Senior Admins can put them in the bank.\nChecking and savings stay: your rank can't see or take those.\n\n", found.wallet())
                : String.format(Locale.ROOT, "%,d coins: %,d in the wallet, %,d in checking and %,d in savings.\nAll of it goes to the server's bank, and everyone sees that you did it.\n\n",
                        found.total(), found.wallet(), found.checking(), found.savings());
        ConfirmScreen ask = new ConfirmScreen(yes -> {
            mc.gui.setScreen(null);
            if (!yes) {
                say(mc, "Cancelled, nothing was taken", ChatFormatting.GRAY);
                return;
            }
            job = new Job(player, info.getProfile().id().toString(), walletOnly ? me : null);
            // Once more, as they may have spent or won some since the question.
            send(job.count());
        }, Component.literal("Take all of " + player + "'s coins?").withStyle(ChatFormatting.RED, ChatFormatting.BOLD),
                Component.literal(text).append(Component.literal("Only the bank or you can give them back.").withStyle(ChatFormatting.RED)),
                Component.literal("Take the coins"), Component.literal("Cancel"));
        mc.gui.setScreen(ask);
        // A second in which nothing can be clicked, so a double click doesn't answer it.
        ask.setDelay(20);
    }

    /** What happens after the yes, from one line of the server to the next. */
    static final class Job {
        private enum Step {
            COUNT, SAVINGS, TAKE
        }

        /** How often it goes again for coins that came in meanwhile, such as interest or a chat reaction. */
        private static final int TRIES = 5;

        final String player;
        private final String id;
        /** Who gets the coins of the wallet, or null to put everything in the bank. */
        private final @Nullable String me;
        private Step step = Step.COUNT;
        private int tries;
        private boolean donated;
        private long first = -1, last;
        /** What came into your own wallet. */
        long taken;
        /** Set at the end. */
        @Nullable String result;
        boolean done;

        Job(String player, String id, @Nullable String me) {
            this.player = player;
            this.id = id;
            this.me = me;
        }

        String count() {
            step = Step.COUNT;
            return (me == null ? "economy info " : "wallet ") + id;
        }

        /** @return the command to send now, or null to go on waiting */
        @Nullable String next(String line) {
            // What they gave to the bank before pays their tax first, so less is taken.
            if (line.startsWith("Donations covered ")) {
                donated = true;
                return null;
            }
            if (refused(line) || line.equals("Player not found!")) {
                result = refused(line) ? "The server doesn't let you do this." : player + " just left.";
                result += first >= 0 && tries > 0 ? " Some coins may be taken already." : " Nothing was taken.";
                return null;
            }
            boolean sent = line.equals("Command sent.") || line.startsWith("Unknown error sending") || line.startsWith("Error sending command") || line.startsWith("You cannot run blocked");
            switch (step) {
                case COUNT -> {
                    Accounts now = me == null ? accounts(line) : wallet(line);
                    if (now == null || !now.player().equalsIgnoreCase(player)) return null;
                    last = now.total();
                    if (first < 0) first = last;
                    if (last == 0) {
                        done = true;
                        result = String.format(Locale.ROOT, me == null ? "%s is at 0 coins, confirmed. About %,d went to the server's bank."
                                : "%s's wallet is at 0, confirmed. You have %,d coins of theirs now.", player, me == null ? first : taken);
                    } else if (tries++ >= TRIES) {
                        result = String.format(Locale.ROOT, donated ? "%s still has %,d coins. What they donated to the bank paid the tax instead. Try again until that's used up."
                                : "%s still has %,d coins, the server doesn't take the rest.", player, last);
                    } else if (me != null) {
                        step = Step.TAKE;
                        return "gcmd " + id + " pay " + me + " " + now.wallet();
                    } else if (now.savings() > 0) {
                        step = Step.SAVINGS;
                        return "gcmd " + id + " bank unsave " + now.savings();
                    } else {
                        return tax();
                    }
                    return null;
                }
                case SAVINGS -> {
                    return sent ? tax() : null;
                }
                default -> {
                    CoinShare.Coins got = me == null ? null : CoinShare.paid(line);
                    if (got != null && got.player().equalsIgnoreCase(player)) taken += got.amount();
                    boolean taxed = line.contains("Taxing " + player + " 100%") || line.startsWith(player + " has no coins in their wallet or checking");
                    return (me == null ? taxed : sent) ? count() : null;
                }
            }
        }

        private String tax() {
            step = Step.TAKE;
            return "economy tax " + id + " 100";
        }
    }

    private static boolean refused(String line) {
        return line.startsWith("You do not have permission") || line.startsWith("Unknown or incomplete command");
    }

    static @Nullable Accounts accounts(String line) {
        Matcher found = ACCOUNTS.matcher(line);
        if (!found.matches()) return null;
        try {
            return new Accounts(found.group(1), number(found.group(2)), number(found.group(3)), number(found.group(4)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static @Nullable Accounts wallet(String line) {
        CoinShare.Coins coins = CoinShare.balance(line);
        return coins == null ? null : new Accounts(coins.player(), coins.amount(), 0, 0);
    }

    private static long number(String text) {
        return Long.parseLong(text.replaceAll("\\D", ""));
    }

    static @Nullable PlayerInfo online(Minecraft mc, String player) {
        if (mc.getConnection() == null) return null;
        for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) if (info.getProfile().name().equalsIgnoreCase(player)) return info;
        return null;
    }

    private static void say(Minecraft mc, String text, ChatFormatting color) {
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text).withStyle(color));
    }
}
