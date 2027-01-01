package tfmadminpanel;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;
import tfmadminpanel.compat.LoaderPlatform;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Takes a number of coins out of a player's wallet into yours, at once and without a question: what someone won in a chat
 * reaction, or what a pickpocket tool takes. It's "/gcmd player pay you coins". If they have less than that, it takes what's left.
 */
public final class CoinGrab {
    /** Everything in the wallet. */
    static final long ALL = Long.MAX_VALUE;
    private static final long ANSWER_MS = 10_000;
    private static final int MAX_WAITING = 10;
    private static final Pattern PICK = Pattern.compile("(all|\\d{1,15})\\s+(\\w{1,16})", Pattern.CASE_INSENSITIVE);

    /** The first one is running. */
    private static final Deque<Job> JOBS = new ArrayDeque<>();
    /** Win lines whose coins were taken, so a second click doesn't take as much again. */
    private static final Set<String> TAKEN = new HashSet<>();
    private static long until;

    private CoinGrab() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (!JOBS.isEmpty() && !overlay && message != null) read(message.getString().strip());
        });
    }

    /**
     * Takes what a player won, from the line that says so.
     *
     * @param share if everyone online gets a part, instead of all of it being for you
     */
    static void win(String line, boolean share) {
        ChatMenu.Win win = ChatMenu.win(line);
        if (win == null) return;
        if (!TAKEN.add(line)) {
            say("You took that one already", ChatFormatting.YELLOW);
            return;
        }
        if (!start(win.player(), win.coins(), line, share)) TAKEN.remove(line);
    }

    /** What the bind action {@code @pickpocket} does, with "10 Name" or "all Name". */
    static void pick(String argument) {
        Matcher pick = PICK.matcher(argument.strip());
        if (!pick.matches()) {
            say("Use @pickpocket with a number or all, such as @pickpocket 10 {player}", ChatFormatting.RED);
            return;
        }
        long coins = pick.group(1).equalsIgnoreCase("all") ? ALL : Long.parseLong(pick.group(1));
        if (coins > 0) start(pick.group(2), coins, null, false);
    }

    private static boolean start(String player, long coins, @Nullable String line, boolean share) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        String me = mc.player.getScoreboardName();
        if (player.equalsIgnoreCase(me)) {
            say("That's you", ChatFormatting.RED);
            return false;
        }
        if (Confiscate.busy() || CoinShare.busy() || JOBS.size() >= MAX_WAITING) {
            say("Still busy with someone else's coins", ChatFormatting.RED);
            return false;
        }
        PlayerInfo info = Confiscate.online(mc, player);
        if (info == null) {
            say(player + " is offline, and the server can't take coins from offline accounts", ChatFormatting.RED);
            return false;
        }
        Job job = new Job(info.getProfile().name(), info.getProfile().id().toString(), me, coins, line,
                share ? CoinShare.others(mc, info.getProfile().name()) : 0);
        JOBS.addLast(job);
        if (JOBS.size() == 1) send(job.first());
        return true;
    }

    static boolean busy() {
        return !JOBS.isEmpty();
    }

    /** Every client tick: gives up if the server doesn't answer. */
    static void tick(Minecraft mc) {
        if (JOBS.isEmpty()) return;
        if (mc.player == null) {
            JOBS.clear();
        } else if (System.currentTimeMillis() > until) {
            Job job = JOBS.getFirst();
            job.result = "No answer about the coins of " + job.player + ", look at their wallet before you try again";
            finish(job);
        }
    }

    private static void send(String command) {
        until = System.currentTimeMillis() + ANSWER_MS;
        AdminPresets.enqueue(command);
    }

    private static void read(String line) {
        Job job = JOBS.getFirst();
        String command = job.next(line);
        if (job.result != null) finish(job);
        else if (command != null) {
            send(command);
            if (job.step == Job.Step.SHARE) send("wallet " + job.id);
        }
    }

    private static void finish(Job job) {
        JOBS.removeFirst();
        if (job.taken == 0 && job.line != null) TAKEN.remove(job.line);
        Minecraft mc = Minecraft.getInstance();
        // The server already said in chat how much came in.
        if (job.done && mc.player != null) mc.player.sendOverlayMessage(Component.literal(job.result).withStyle(ChatFormatting.GOLD));
        else say(job.result, ChatFormatting.YELLOW);
        if (!JOBS.isEmpty()) send(JOBS.getFirst().first());
    }

    private static void say(String text, ChatFormatting color) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    /** One player's coins, from one line of the server to the next. */
    static final class Job {
        private enum Step {
            PAY, LOOK, SHARE, REST
        }

        final String player;
        private final String id;
        private final String me;
        private final long want;
        /** The win line it's for, or null. */
        final @Nullable String line;
        /** How many players get a part, or 0 if all of it is for you. */
        private final int others;
        private Step step;
        private long each, rest;
        long taken;
        /** Set at the end. */
        @Nullable String result;
        /** If all of it came in. */
        boolean done;

        Job(String player, String id, String me, long want, @Nullable String line, int others) {
            this.player = player;
            this.id = id;
            this.me = me;
            this.want = want;
            this.line = line;
            this.others = others;
        }

        String first() {
            if (want == ALL || others > 0) return look();
            step = Step.PAY;
            return pay(want);
        }

        private String look() {
            step = Step.LOOK;
            return "wallet " + id;
        }

        private String pay(long coins) {
            return "gcmd " + id + " pay " + me + " " + coins;
        }

        /** @return the command to send now, or null to go on waiting */
        @Nullable String next(String line) {
            if (Confiscate.refused(line)) {
                result = "The server doesn't let you do this";
                return null;
            }
            if (line.equals("Player not found!")) {
                result = player + " just left, nothing was taken";
                return null;
            }
            if (line.startsWith("You cannot run blocked")) {
                result = "The server blocks /pay for " + player + ", nothing was taken";
                return null;
            }
            if (step == Step.LOOK) {
                CoinShare.Coins has = CoinShare.balance(line);
                if (has == null || !has.player().equalsIgnoreCase(player)) return null;
                if (has.amount() == 0) {
                    result = player + "'s wallet is empty";
                    return null;
                }
                long coins = Math.min(want, has.amount());
                if (others > 0) {
                    each = CoinShare.share(coins, others);
                    rest = coins - each * others;
                    // Too few for everyone: then all of it is for you.
                    if (each > 0) {
                        step = Step.SHARE;
                        return CoinShare.payAll(id, each);
                    }
                }
                step = Step.REST;
                return pay(coins);
            }
            CoinShare.Coins got = CoinShare.paid(line);
            if (got != null && got.player().equalsIgnoreCase(player)) taken += got.amount();
            if (step == Step.SHARE) {
                // The wildcard says "Command sent." for each player. The balance asked for right after it comes once all were paid.
                CoinShare.Coins left = CoinShare.balance(line);
                if (left == null || !left.player().equalsIgnoreCase(player)) return null;
                if (taken == 0) {
                    result = player + " didn't pay everyone, look at their wallet";
                    return null;
                }
                if (rest > 0 && left.amount() >= rest) {
                    step = Step.REST;
                    return pay(rest);
                }
                shared();
                return null;
            }
            // This comes after the payment, and also when they couldn't pay: only they are told why.
            if (!line.equals("Command sent.") && !line.startsWith("Unknown error sending") && !line.startsWith("Error sending command")) return null;
            if (each > 0) {
                shared();
                return null;
            }
            if (taken > 0) {
                done = want == ALL || taken >= want;
                result = String.format(Locale.ROOT, done ? "Took %,d coins from %s" : "Took %,d coins from %s, that's all they had left", taken, player);
                return null;
            }
            if (step == Step.PAY) return look();
            result = player + " didn't pay, nothing was taken";
            return null;
        }

        private void shared() {
            done = true;
            result = String.format(Locale.ROOT, "Shared what %s won: %,d each for %d players, %,d of it to you", player, each, others, taken);
        }
    }
}
