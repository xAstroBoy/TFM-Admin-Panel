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
 * Splits all the coins in a player's wallet between everyone online. It reads the balance first. Then either the player pays
 * everyone directly, or pays it all to you, and once those coins have arrived you pay everyone.
 */
public final class CoinShare {
    private static final Pattern BALANCE = Pattern.compile("(\\w{1,16})'s wallet balance: (\\d[\\d.,'’\\s\\u00A0\\u202F]*) coins\\.");
    private static final Pattern PAID = Pattern.compile("(\\w{1,16}) paid you (\\d[\\d.,'’\\s\\u00A0\\u202F]*) coins\\. Your wallet now has .+ coins\\.");
    private static final Pattern NAME = Pattern.compile("\\w{1,16}");
    /** How long to wait for the balance, and for the coins to arrive. */
    private static final long READ_MS = 10_000, TAKE_MS = 15_000;

    /** What a line of the server says: whose coins, and how many. */
    record Coins(String player, long amount) {
    }

    private enum Step { NONE, READ, TAKE }

    private static Step step = Step.NONE;
    private static String player = "";
    /** What's in the wallet, and what each player gets of it. */
    private static long amount, each;
    private static long until;
    private static boolean take;

    private CoinShare() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (step != Step.NONE && !overlay && message != null) read(message.getString().strip());
        });
    }

    /**
     * Reads the balance and then asks, with the amounts. Nothing is paid without a yes.
     *
     * @param through if the coins go to you first and you pay everyone, instead of the player paying everyone directly
     */
    static void start(String target, boolean through) {
        player = target;
        take = through;
        step = Step.READ;
        until = System.currentTimeMillis() + READ_MS;
        AdminPresets.enqueue("wallet " + target);
    }

    private static void read(String line) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || System.currentTimeMillis() > until) {
            step = Step.NONE;
            return;
        }
        if (step == Step.READ) {
            Coins found = coins(BALANCE, line);
            if (found == null || !found.player().equalsIgnoreCase(player)) return;
            step = Step.NONE;
            player = found.player();
            amount = found.amount();
            String me = mc.player.getScoreboardName();
            boolean own = player.equalsIgnoreCase(me);
            int others = others(mc, take ? me : player);
            if (share(amount, others) == 0) {
                say(mc, player + " has " + amount + " coins, too few for " + others + " players", ChatFormatting.RED);
                return;
            }
            each = share(amount, others);
            ConfirmScreen ask = new ConfirmScreen(yes -> {
                mc.gui.setScreen(null);
                if (yes) pay(mc, me, own);
                else say(mc, "Cancelled, no coins were moved", ChatFormatting.GRAY);
            }, Component.literal(own ? "Share all your coins?" : "Share all of " + player + "'s coins?").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                    question(own, others), Component.literal("Share the coins"), Component.literal("Cancel"));
            mc.gui.setScreen(ask);
            // A second in which nothing can be clicked, so a double click doesn't answer it.
            ask.setDelay(20);
            return;
        }
        Coins paid = coins(PAID, line);
        if (paid != null && paid.player().equalsIgnoreCase(player) && paid.amount() == amount) {
            step = Step.NONE;
            // Counted again, as someone may have joined or left since.
            int others = others(mc, mc.player.getScoreboardName());
            each = Math.min(each, share(amount, others));
            if (each == 0) {
                say(mc, "You have the " + amount + " coins, but they're too few for " + others + " players", ChatFormatting.RED);
                return;
            }
            AdminPresets.enqueue(payAll("", each));
            say(mc, "Took " + amount + " coins from " + player + ", paying " + others + " players " + each + " each", ChatFormatting.GREEN);
        } else if (line.equals("Command sent.")) {
            // The coins are announced before this line, so they didn't come.
            step = Step.NONE;
            say(mc, player + " couldn't pay the " + amount + " coins, so nobody was paid", ChatFormatting.RED);
        }
    }

    private static Component question(boolean own, int others) {
        String how = own ? "You pay" : take ? player + " pays you all of it, then you pay" : player + " pays";
        String left = own || take ? "" : " You get one of the shares.";
        return Component.literal(String.format(Locale.ROOT, "%,d coins in the wallet.\n%s %,d coins to each of %d players online.%s\n\n",
                amount, how, each, others, left)).append(Component.literal("This can't be undone.").withStyle(ChatFormatting.RED));
    }

    /** After the yes. */
    private static void pay(Minecraft mc, String me, boolean own) {
        if (take && !own) {
            step = Step.TAKE;
            until = System.currentTimeMillis() + TAKE_MS;
            AdminPresets.enqueue("gcmd " + player + " pay " + me + " " + amount);
            return;
        }
        // Never more each than the question said, and less if more players have joined.
        each = Math.min(each, share(amount, others(mc, player)));
        if (each > 0) AdminPresets.enqueue(payAll(own ? "" : player, each));
        else say(mc, "Too many players online now, no coins were moved", ChatFormatting.RED);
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

    /** What each of them gets. The rest that can't be split stays with whoever pays. */
    static long share(long coins, int players) {
        return players <= 0 ? 0 : coins / players;
    }

    /** @param payer who pays everyone, or empty for you */
    static String payAll(String payer, long each) {
        return "wildcard " + (payer.isEmpty() ? "" : "gcmd " + payer + " ") + "pay ? " + each;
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
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(text).withStyle(color));
    }
}
