package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Splits all the coins in a player's wallet between everyone online. A single "/wildcard gcmd player pay ? coins" makes the
 * player pay everyone. What couldn't be split goes to you, until the server says their wallet is at 0.
 */
public final class CoinShare {
    private static final Pattern BALANCE = Pattern.compile("(\\w{1,16})'s wallet balance: (\\d[\\d.,'’\\s\\u00A0\\u202F]*) coins\\.");
    private static final Pattern PAID = Pattern.compile("(\\w{1,16}) paid you (\\d[\\d.,'’\\s\\u00A0\\u202F]*) coins\\. Your wallet now has .+ coins\\.");
    private static final Pattern NAME = Pattern.compile("\\w{1,16}");
    /** How long to wait for each answer of the server. */
    private static final long ANSWER_MS = 10_000;

    /** What a line of the server says: whose coins, and how many. */
    record Coins(String player, long amount) {
    }

    /** Whose wallet is being read before the question, or empty. */
    private static String reading = "";
    private static @Nullable Job job;
    private static long until;

    private CoinShare() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if ((job != null || !reading.isEmpty()) && !overlay && message != null) read(message.getString().strip());
        });
    }

    /** Reads the balance and then asks, with the amounts. Nothing is paid without a yes. */
    static void start(String target) {
        Minecraft mc = Minecraft.getInstance();
        if (job != null) {
            say(mc, "Still sharing the coins of " + job.player, ChatFormatting.RED);
            return;
        }
        reading = target;
        send("wallet " + target);
    }

    /** Every client tick: gives up if the server doesn't answer. */
    static void tick(Minecraft mc) {
        if (job == null && reading.isEmpty()) return;
        if (mc.player == null) {
            job = null;
            reading = "";
        } else if (System.currentTimeMillis() > until) {
            String who = job == null ? reading : job.player;
            String held = job == null ? "" : job.held();
            job = null;
            reading = "";
            say(mc, "No answer about the coins of " + who + "." + held, ChatFormatting.RED);
        }
    }

    private static void send(String command) {
        until = System.currentTimeMillis() + ANSWER_MS;
        AdminPresets.enqueue(command);
    }

    private static void read(String line) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        String me = mc.player.getScoreboardName();
        if (job != null) {
            Job now = job;
            String command = now.next(line, others(mc, me));
            if (now.result != null) {
                job = null;
                say(mc, now.result, now.done ? ChatFormatting.GREEN : ChatFormatting.RED);
            } else if (command != null) {
                send(command);
                // Read again right after everyone was paid, to see that it worked and what's left.
                if (command.startsWith("wildcard ")) send("wallet " + now.player);
            }
            return;
        }
        Coins found = balance(line);
        if (found == null || !found.player().equalsIgnoreCase(reading)) return;
        reading = "";
        ask(mc, me, found);
    }

    private static void ask(Minecraft mc, String me, Coins found) {
        String player = found.player();
        boolean own = player.equalsIgnoreCase(me);
        int others = others(mc, me);
        long each = share(found.amount(), others);
        if (each == 0) {
            say(mc, player + " has " + found.amount() + " coins, too few to share between " + others + " players", ChatFormatting.RED);
            return;
        }
        String text = own
                ? String.format(Locale.ROOT, "%,d coins in the wallet.\nYou pay %,d coins to each of %d players online.\n\n", found.amount(), each, others)
                : String.format(Locale.ROOT, "%,d coins in the wallet.\n%s pays %,d coins to each of the %d others online, you too.\nWhat's left over goes to you, and %s ends up with 0.\n\n",
                        found.amount(), player, each, others, player);
        ConfirmScreen ask = new ConfirmScreen(yes -> {
            mc.gui.setScreen(null);
            if (!yes) say(mc, "Cancelled, no coins were moved", ChatFormatting.GRAY);
            else if (own) payOwn(mc, me, found.amount(), each);
            else {
                job = new Job(player, me, each);
                // Once more, as they may have spent or won some since the question.
                send("wallet " + player);
            }
        }, Component.literal(own ? "Share all your coins?" : "Share all of " + player + "'s coins?").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                Component.literal(text).append(Component.literal("This can't be undone.").withStyle(ChatFormatting.RED)),
                Component.literal("Share the coins"), Component.literal("Cancel"));
        mc.gui.setScreen(ask);
        // A second in which nothing can be clicked, so a double click doesn't answer it.
        ask.setDelay(20);
    }

    private static void payOwn(Minecraft mc, String me, long amount, long asked) {
        // Never more each than the question said, and less if more players have joined.
        long each = Math.min(asked, share(amount, others(mc, me)));
        if (each > 0) AdminPresets.enqueue(payAll(me, each));
        else say(mc, "Too many players online now, no coins were moved", ChatFormatting.RED);
    }

    /** What happens after the yes, from one line of the server to the next. */
    static final class Job {
        /** How often it takes coins that came in meanwhile, for example from a chat reaction. */
        private static final int TRIES = 6;

        final String player;
        private final String me;
        /** The most that the question said for each. */
        private final long most;
        /** What everyone gets, 0 before that, and what was in the wallet just before. */
        private long each, before;
        /** What the player has paid you of the rest. */
        private long taken;
        /** What the player was told to pay you, 0 while waiting for the balance. */
        private long asked;
        private int tries, paid;
        private boolean shared;
        /** Set at the end. */
        @Nullable String result;
        boolean done;

        Job(String player, String me, long most) {
            this.player = player;
            this.me = me;
            this.most = most;
        }

        private String take(long coins) {
            asked = coins;
            tries++;
            return "gcmd " + player + " pay " + me + " " + coins;
        }

        /** @return the command to send now, or null to go on waiting */
        @Nullable String next(String line, int others) {
            if (asked > 0) {
                Coins got = CoinShare.paid(line);
                if (got != null && got.player().equalsIgnoreCase(player) && got.amount() == asked) taken += asked;
                // The coins are announced before this line, so here they didn't come. The balance tells why.
                else if (!line.equals("Command sent.")) return null;
                asked = 0;
                return "wallet " + player;
            }
            Coins left = balance(line);
            if (left == null || !left.player().equalsIgnoreCase(player)) return null;
            if (each == 0) {
                // Never more each than the question said, the rest comes to you anyway.
                each = Math.min(most, share(left.amount(), others));
                if (each == 0) {
                    result = player + " has only " + left.amount() + " coins now, nobody was paid.";
                    return null;
                }
                before = left.amount();
                paid = others;
                return payAll(player, each);
            }
            if (!shared) {
                // Everyone was paid at once, so a wallet that's hardly lighter means that the server refused.
                if (left.amount() > before - each * paid / 2) {
                    result = "The server didn't share the coins. " + player + " still has " + left.amount() + ".";
                    return null;
                }
                shared = true;
            }
            if (left.amount() > 0) {
                if (tries < TRIES) return take(left.amount());
                result = player + " still has " + left.amount() + " coins." + held();
                return null;
            }
            done = true;
            result = String.format(Locale.ROOT, "%s is at 0 coins, confirmed. %d players got %,d coins each, and you got the %,d left over.",
                    player, paid, each, taken);
            return null;
        }

        /** Where the coins are if it stops here. */
        String held() {
            if (shared) return " Everyone was paid " + each + " coins each, but their wallet isn't confirmed at 0.";
            return each > 0 ? " The server was told to share them, look at the chat before you try again." : " Nobody was paid.";
        }
    }

    static @Nullable Coins balance(String line) {
        return coins(BALANCE, line);
    }

    static @Nullable Coins paid(String line) {
        return coins(PAID, line);
    }

    private static @Nullable Coins coins(Pattern pattern, String line) {
        Matcher matcher = pattern.matcher(line);
        if (!matcher.matches()) return null;
        try {
            return new Coins(matcher.group(1), Long.parseLong(matcher.group(2).replaceAll("\\D", "")));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** What each of them gets. The rest that can't be split stays with you. */
    static long share(long coins, int players) {
        return players <= 0 ? 0 : coins / players;
    }

    /** Seen working on the server on 30 December 2026, while a plain "wildcard pay ? coins" did nothing there. */
    static String payAll(String payer, long each) {
        return "wildcard gcmd " + payer + " pay ? " + each;
    }

    /** Everyone online but the one who pays, as the server lets nobody pay themselves. */
    private static int others(Minecraft mc, String payer) {
        if (mc.getConnection() == null) return 0;
        return (int) mc.getConnection().getOnlinePlayers().stream()
                .map(info -> info.getProfile().name())
                .filter(name -> !name.equalsIgnoreCase(payer) && NAME.matcher(name).matches())
                .count();
    }

    private static void say(Minecraft mc, String text, ChatFormatting color) {
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text).withStyle(color));
    }
}
