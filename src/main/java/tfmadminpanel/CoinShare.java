package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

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
    /** How long to wait for the balance, and for you to send the command and the coins to arrive. */
    private static final long READ_MS = 10_000, TAKE_MS = 60_000;

    /** What a line of the server says: whose coins, and how many. */
    record Coins(String player, long amount) {
    }

    private enum Step { NONE, READ, TAKE }

    private static Step step = Step.NONE;
    private static String player = "";
    private static long amount, until;
    private static boolean take, now;

    private CoinShare() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (step != Step.NONE && !overlay && message != null) read(message.getString().strip());
        });
    }

    /**
     * @param through if the coins go to you first and you pay everyone, instead of the player paying everyone directly
     * @param run     if it's done at once, instead of putting the command in chat first
     */
    static void start(String target, boolean through, boolean run) {
        player = target;
        take = through;
        now = run;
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
            String command;
            if (own) {
                command = payAll("", amount, others);
            } else if (take) {
                step = Step.TAKE;
                until = System.currentTimeMillis() + TAKE_MS;
                command = "gcmd " + player + " pay " + me + " " + amount;
            } else {
                command = payAll(player, amount, others);
            }
            if (now) AdminPresets.enqueue(command);
            else ChatPrefill.prefillLiteral(mc, "/" + command);
            return;
        }
        Coins paid = coins(PAID, line);
        if (paid != null && paid.player().equalsIgnoreCase(player) && paid.amount() == amount) {
            step = Step.NONE;
            // Counted again, as someone may have joined or left since.
            int others = others(mc, mc.player.getScoreboardName());
            long each = share(amount, others);
            if (each == 0) {
                say(mc, "You have the " + amount + " coins, but they're too few for " + others + " players", ChatFormatting.RED);
                return;
            }
            AdminPresets.enqueue(payAll("", amount, others));
            say(mc, "Took " + amount + " coins from " + player + ", paying " + others + " players " + each + " each", ChatFormatting.GREEN);
        } else if (line.equals("Command sent.")) {
            // The coins are announced before this line, so they didn't come.
            step = Step.NONE;
            say(mc, player + " couldn't pay the " + amount + " coins, so nobody was paid", ChatFormatting.RED);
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

    /** What each of them gets. The rest that can't be split stays with whoever pays. */
    static long share(long coins, int players) {
        return players <= 0 ? 0 : coins / players;
    }

    /** @param payer who pays everyone, or empty for you */
    static String payAll(String payer, long coins, int players) {
        return "wildcard " + (payer.isEmpty() ? "" : "gcmd " + payer + " ") + "pay ? " + share(coins, players);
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
