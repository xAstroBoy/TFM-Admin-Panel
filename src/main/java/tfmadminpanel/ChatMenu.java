package tfmadminpanel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the right-click menu of a chat line offers: a few rows, each with a submenu.
 * Plain data without game classes, so the whole menu can be built and drawn outside the game.
 */
public final class ChatMenu {
    /** How serious an entry is, which picks its colour. */
    public enum Tone { PLAIN, GOOD, MILD, STRONG, SEVERE }

    public enum Kind {
        /** Sends the command at once. Only for look-ups and for moving yourself. */
        RUN,
        /** Puts the command in chat, to finish it by hand. */
        FILL,
        /** Changes something for a player: a click puts it in chat, Shift+click sends it. */
        ASK,
        COPY,
        /** Something the game side does, by name. */
        DO
    }

    /** @param text the command with its slash, the text to copy, or the name of what to do */
    public record Action(Kind kind, String text) {
    }

    /**
     * @param icon    an item id
     * @param hover   lines for the tooltip, the first one says exactly what happens
     * @param divider if a new section starts here
     */
    public record Entry(String label, String icon, Tone tone, Action action, String hover, boolean divider) {
        Entry divided() {
            return new Entry(label, icon, tone, action, hover, true);
        }
    }

    /**
     * @param click what a click on the row itself does, which is never a punishment: the action of one
     *              of its entries, or its own if it has none. Null for nothing
     * @param hover the tooltip of a row without entries. One with entries would cover them
     */
    public record Row(String label, String icon, Tone tone, String hover, Action click, List<Entry> entries, boolean divider) {
    }

    public record Reason(String label, String text) {
    }

    /**
     * What is known about the clicked line.
     *
     * @param player     who the line is about, or empty
     * @param ips        the addresses on the line
     * @param ip         the first of them, or else the player's known address, or empty
     * @param coords     "x y z" or empty
     * @param travel     the command that goes there, or empty
     * @param command    the command on the line with its slash, or empty
     * @param spy        "Sign" or "Book" for a line of Sign Spy, else empty
     * @param spyActions the buttons the server put on that line
     * @param spyPlace   if it's known where the sign is
     * @param record     today's punishments in words, or empty
     * @param counted    if anything of today counts against the player
     * @param ownName    if the menu doesn't offer the name and UUID to copy by itself
     * @param reply      if the menu has its own way to message the player
     * @param written    if somebody wrote the line, so there's text to translate
     */
    public record Line(String clean, String player, boolean online, String uuid, List<String> ips, String ip,
                       String coords, String travel, String command, boolean joinLeave, boolean kill,
                       String spy, List<String> spyActions, boolean spyPlace,
                       int smites, int smiteLimit, String record, boolean counted,
                       boolean ownName, boolean reply, boolean written, String coTime, List<Reason> reasons) {
    }

    /** @param copy what is added to the menu's own Copy row */
    public record Menu(List<Entry> copy, List<Row> rows) {
    }

    public static final String HEAD = "player_head";
    private static final int REASONS = 8;
    private static final int COPIED_IPS = 3;

    private static final Map<String, String> REASON_ICONS = Map.of(
            "Creative PvP", "diamond_sword",
            "God mode PvP", "totem_of_undying",
            "Command spam", "repeater",
            "Minor grief", "flint_and_steel",
            "Troll pots", "splash_potion",
            "Broadcast spam", "goat_horn",
            "Racism", "barrier",
            "E-dating", "poppy");

    private static final Pattern WIN = Pattern.compile("^(\\w{1,16}) won the chat reaction in [\\d.,]+s and earned (\\d[\\d.,]{0,14}) coins!$");

    /** Who won a chat reaction, and how many coins. */
    record Win(String player, long coins) {
    }

    private ChatMenu() {
    }

    /** What a win line of the chat reactions says. Null for any other line, and if nothing was paid. */
    static Win win(String line) {
        Matcher found = WIN.matcher(LineSubject.withoutTime(line));
        if (!found.find()) return null;
        long coins = Long.parseLong(found.group(2).replaceAll("\\D", ""));
        return coins == 0 ? null : new Win(found.group(1), coins);
    }

    public static Menu build(Line line) {
        String p = line.player();
        String ip = line.ip();
        List<Row> rows = new ArrayList<>();

        Win win = win(line.clean());
        if (win != null) {
            rows.add(new Row("Confiscate " + win.coins(), "gold_ingot", Tone.STRONG, "/gcmd " + win.player() + " pay <you> " + win.coins()
                    + "\nClick: takes what they won, at once.\nIf they spent it already, what's left in their wallet",
                    new Action(Kind.DO, "confiscatewin"), List.of(), false));
            rows.add(new Row("Share " + win.coins(), "sunflower", Tone.STRONG, "/wildcard gcmd " + win.player() + " pay ? <part>"
                    + "\nClick: " + win.player() + " pays what they won to everyone online, at once.\nWhat can't be split goes to you",
                    new Action(Kind.DO, "sharewin"), List.of(), false));
        }
        if (!line.spy().isEmpty()) rows.add(spyRow(line));
        if (line.written()) {
            rows.add(new Row("Translate", "writable_book", Tone.PLAIN, "Shows it in your language, only to you.\nThe text goes to mymemory.translated.net, without names",
                    new Action(Kind.DO, "translate"), List.of(), false));
        }
        if (!line.command().isEmpty()) rows.add(commandRow(line));
        if (!p.isEmpty()) {
            if (line.joinLeave()) {
                Entry ban = fill("Ban name", "name_tag", Tone.SEVERE, "/banname " + p);
                rows.add(new Row(ban.label(), ban.icon(), ban.tone(), ban.hover(), ban.action(), List.of(), false));
            }
            rows.add(playerRow(line));
            rows.add(goRow(line));
            if (line.online()) {
                rows.add(reasonRow(line, "Warn", "bell", Tone.MILD, "/warn ", true));
                rows.add(reasonRow(line, "Smite", "trident", Tone.STRONG, "/smite ", false));
                rows.add(holdRow(p));
            }
            rows.add(banRow(line));
            rows.add(coinsRow(line));
            rows.add(moreRow(line));
        } else {
            if (!line.coords().isEmpty()) rows.add(goRow(line));
            if (!ip.isEmpty()) {
                rows.add(ipRow(ip));
                Section bans = new Section();
                bans.add(ask("Ban this IP", "ender_eye", Tone.SEVERE, "/banip " + ip));
                bans.gap();
                bans.add(ask("Unban IP", "lime_dye", Tone.GOOD, "/unbanip " + ip));
                rows.add(new Row("Ban", "mace", Tone.SEVERE, null, null, bans.list, true));
            }
        }
        return new Menu(copies(line), rows);
    }

    private static List<Entry> copies(Line line) {
        Section out = new Section();
        if (!line.clean().isEmpty()) out.add(copy("Clean text", "feather", line.clean()));
        if (line.ownName() && !line.player().isEmpty()) {
            out.add(copy("Name", "name_tag", line.player()));
            if (!line.uuid().isEmpty()) out.add(copy("UUID", "name_tag", line.uuid()));
        }
        List<String> ips = line.ips().isEmpty() && !line.ip().isEmpty() ? List.of(line.ip()) : line.ips();
        for (String ip : ips.subList(0, Math.min(COPIED_IPS, ips.size()))) out.add(copy(ip, "ender_eye", ip));
        if (!line.coords().isEmpty()) out.add(copy("Coordinates", "compass", line.coords()));
        if (!line.clean().isEmpty()) {
            String to = line.player().isEmpty() ? "" : "\nShift+click: for " + line.player() + " only";
            out.add(act("/tellraw", "command_block", Tone.PLAIN, "tellraw",
                    "Copies /tellraw @a with the line's colours" + to));
            out.add(act("/tellraw, all of it", "repeating_command_block", Tone.PLAIN, "tellrawfull",
                    "Copies /tellraw @a with the hover and click parts too" + to));
        }
        return out.list;
    }

    private static Row spyRow(Line line) {
        boolean sign = line.spy().equals("Sign");
        Section entries = new Section();
        for (int i = 0; i < line.spyActions().size(); i++) {
            entries.add(act(line.spyActions().get(i), "spyglass", Tone.PLAIN, "spy" + i, "Opens it here, without going there"));
        }
        if (line.spyPlace()) {
            entries.gap();
            entries.add(act("Go to and edit", "ender_pearl", Tone.PLAIN, "spygo", "Takes you to the sign and opens it for editing"));
        }
        Entry first = entries.list.isEmpty() ? null : entries.list.getFirst();
        return new Row(line.spy(), sign ? "oak_sign" : "writable_book", Tone.PLAIN,
                first == null ? null : first.hover(), first == null ? null : first.action(), entries.list, false);
    }

    private static Row commandRow(Line line) {
        Section entries = new Section();
        Entry toChat = fill("To chat", "command_block", Tone.PLAIN, line.command());
        entries.add(toChat);
        entries.add(copy("Copy", "paper", line.command()));
        if (!line.player().isEmpty() && line.online()) {
            entries.gap();
            entries.add(ask("Block their commands", "barrier", Tone.MILD, "/blockcmd " + line.player()));
        }
        return new Row("Command", "command_block", Tone.PLAIN, toChat.hover(), toChat.action(), entries.list, false);
    }

    private static Row playerRow(Line line) {
        String p = line.player();
        Section entries = new Section();
        String today = line.record().isEmpty() ? "" : "\nToday: " + line.record();
        Entry history = act("History", "writable_book", Tone.PLAIN, "history", "/ph on " + p + " and on each of their IPs" + today);
        Entry killCheck = act("Kill check", "golden_sword", Tone.MILD, "killcheck",
                "/whois " + p + "\nSays if the kill was in creative or god mode");
        if (line.kill()) entries.add(killCheck);
        entries.add(history);
        entries.add(act("Alts", "armor_stand", Tone.PLAIN, "alts", "/alts on " + p + " and on each of their IPs"));
        entries.gap();
        entries.add(run("Who is", "book", "/whois " + p));
        entries.add(run("Seen", "clock", "/seen " + p));
        entries.add(run("IPs", "ender_eye", "/findip " + p));
        entries.add(run("Ban info", "iron_bars", "/baninfo " + p));
        entries.add(run("Reports", "paper", "/report list " + p));
        entries.gap();
        entries.add(act("IP info", "compass", Tone.PLAIN, "ipinfo", "Country, provider and VPN check of their IPs"));
        if (!line.ip().isEmpty()) entries.add(act("IP page", "map", Tone.PLAIN, "ippage", "Opens iplocation.net for " + line.ip()));

        Entry first = line.kill() ? killCheck : history;
        return new Row(p, HEAD, Tone.PLAIN, first.hover(), first.action(), entries.list, false);
    }

    private static Row ipRow(String ip) {
        Section entries = new Section();
        Entry info = act("IP info", "compass", Tone.PLAIN, "ipinfo", "Country, provider and VPN check of " + ip);
        entries.add(info);
        entries.add(act("IP page", "map", Tone.PLAIN, "ippage", "Opens iplocation.net for " + ip));
        entries.gap();
        entries.add(run("History", "writable_book", "/ph " + ip));
        entries.add(run("Alts", "armor_stand", "/alts ip " + ip));
        entries.add(run("Ban info", "iron_bars", "/baninfo " + ip));
        return new Row(ip, "ender_eye", Tone.PLAIN, info.hover(), info.action(), entries.list, false);
    }

    private static Row goRow(Line line) {
        String p = line.player();
        Section entries = new Section();
        if (!p.isEmpty() && line.online()) {
            entries.add(run("Go to", "ender_pearl", "/tpo " + p));
            entries.add(ask("Bring here", "lead", Tone.MILD, "/tphere " + p));
            entries.add(act("Spectate", "spyglass", Tone.PLAIN, "spectate", "/gmsp, then /tpo " + p));
            entries.gap();
            entries.add(run("Inventory", "bundle", "/openinv " + p));
            entries.add(run("Ender chest", "ender_eye", "/openender " + p));
        } else if (!p.isEmpty()) {
            entries.add(run("Last place", "recovery_compass", "/tpoffline " + p));
        }
        if (!line.coords().isEmpty()) {
            entries.gap();
            entries.add(run("To " + line.coords(), "compass", line.travel()));
        }
        Entry first = entries.list.getFirst();
        return new Row("Go to", "ender_pearl", Tone.GOOD, first.hover(), first.action(), entries.list, false);
    }

    /** Warn or smite: your own words, or one of the usual reasons. */
    private static Row reasonRow(Line line, String name, String icon, Tone tone, String command, boolean divider) {
        String start = command + line.player();
        boolean smite = name.equals("Smite");
        boolean limit = smite && line.smites() >= line.smiteLimit();
        if (limit) tone = Tone.SEVERE;
        Section entries = new Section();
        Entry own = fill("Type a reason", "writable_book", tone, start);
        if (limit) own = new Entry(own.label(), own.icon(), tone, own.action(), own.hover() + "\nThat's the limit, a ban is due", false);
        entries.add(own);
        entries.gap();
        for (Reason reason : line.reasons().subList(0, Math.min(REASONS, line.reasons().size()))) {
            entries.add(ask(reason.label(), REASON_ICONS.getOrDefault(reason.label(), "paper"), tone, start + " " + reason.text()));
        }

        String label = name;
        if (smite) {
            if (line.smites() > 0) {
                label = name + " " + line.smites() + "/" + line.smiteLimit();
                entries.gap();
                entries.add(act("Forget last smite", "milk_bucket", Tone.GOOD, "forget",
                        "Takes their last smite off your count, for a mistake or a joke.\nThe server's /ph keeps it"));
            }
            if (line.counted()) {
                if (line.smites() == 0) entries.gap();
                entries.add(act("Clear today's count", "water_bucket", Tone.GOOD, "clear",
                        "Sets today's smites and warnings back to 0 on your count.\nThe server's /ph keeps them"));
            }
        }
        return new Row(label, icon, tone, own.hover(), own.action(), entries.list, divider);
    }

    private static Row holdRow(String p) {
        Section entries = new Section();
        entries.add(ask("Mute", "goat_horn", Tone.MILD, "/stfu " + p));
        entries.add(ask("Shush", "feather", Tone.MILD, "/shush " + p));
        entries.add(ask("Block commands", "barrier", Tone.MILD, "/blockcmd " + p));
        entries.gap();
        entries.add(ask("Freeze", "powder_snow_bucket", Tone.MILD, "/freeze " + p + " on"));
        entries.add(ask("Cage", "iron_bars", Tone.STRONG, "/cage " + p));
        entries.add(ask("Lock up, 24h", "iron_door", Tone.STRONG, "/lockup " + p));
        entries.add(ask("Strike", "blaze_rod", Tone.STRONG, "/strikes add " + p));
        entries.gap();
        entries.add(ask("Unfreeze", "magma_cream", Tone.GOOD, "/freeze " + p + " off"));
        entries.add(ask("Uncage", "shears", Tone.GOOD, "/cage -s " + p));
        entries.add(ask("End lock up", "tripwire_hook", Tone.GOOD, "/lockup off " + p));
        entries.add(ask("Take a strike off", "slime_ball", Tone.GOOD, "/strikes remove " + p));
        entries.add(ask("Clear strikes", "milk_bucket", Tone.GOOD, "/strikes clear " + p));
        return new Row("Mute & hold", "lead", Tone.MILD, null, null, entries.list, false);
    }

    private static Row banRow(Line line) {
        String p = line.player();
        Section entries = new Section();
        entries.add(ask("Noob, 5 min", "wooden_sword", Tone.STRONG, "/noob -rb " + p));
        entries.add(ask("Noob, 1 hour", "stone_sword", Tone.STRONG, "/noob -rb " + p + " 1h"));
        entries.add(ask("Noob, 24 hours", "iron_sword", Tone.STRONG, "/noob -rb " + p + " 24h"));
        entries.add(ask("Kick-ban, 5 min", "golden_sword", Tone.STRONG, "/noob -rb -b " + p));
        if (line.online()) entries.add(ask("Kick", "leather_boots", Tone.MILD, "/kick " + p));
        entries.gap();
        entries.add(ask("Ban, 24 hours", "diamond_sword", Tone.SEVERE, "/gtfo " + p));
        entries.add(ask("Ban, keep builds", "brick", Tone.SEVERE, "/gtfo -nrb " + p));
        entries.add(ask("Ban quietly", "netherite_sword", Tone.SEVERE, "/gtfo -s " + p));
        entries.add(ask("Ban their IPs", "ender_eye", Tone.SEVERE, "/banip " + p));
        if (!line.ips().isEmpty()) entries.add(ask("Ban this IP", "ender_pearl", Tone.SEVERE, "/banip " + line.ip()));
        if (!line.joinLeave()) entries.add(ask("Ban name", "name_tag", Tone.SEVERE, "/banname " + p));
        entries.gap();
        entries.add(act("Undo my last ban", "totem_of_undying", Tone.GOOD, "undo",
                "Takes back the ban you gave last, with its rollback"));
        entries.add(ask("Unban", "emerald", Tone.GOOD, "/unban " + p));
        entries.add(ask("Unban, builds back", "golden_apple", Tone.GOOD, "/unban -r " + p));
        if (!line.ip().isEmpty()) entries.add(ask("Unban IP", "lime_dye", Tone.GOOD, "/unbanip " + line.ip()));
        return new Row("Ban", "mace", Tone.SEVERE, null, null, entries.list, false);
    }

    /** The server only knows the accounts of players who are online. */
    private static Row coinsRow(Line line) {
        String p = line.player();
        Section entries = new Section();
        if (!line.online()) {
            entries.add(act("Confiscate when back", "gold_ingot", Tone.SEVERE, "confiscate",
                    p + " is offline, and the server can't take coins from offline accounts.\nClick: you get a button once they're back online"));
            return new Row("Coins", "gold_ingot", Tone.PLAIN, null, null, entries.list, false);
        }
        Entry wallet = run("Wallet", "gold_nugget", "/wallet " + p);
        entries.add(wallet);
        entries.add(senior(run("All accounts", "gold_ingot", "/economy info " + p)));
        entries.gap();
        entries.add(act("Confiscate all", "gold_block", Tone.SEVERE, "confiscate",
                "Takes everything: wallet, checking and savings, into the server's bank.\nBelow Senior Admin only the wallet, and it goes to you"
                        + "\nClick: takes it at once, without asking"));
        entries.add(act("Share their coins", "sunflower", Tone.STRONG, "sharecoins",
                "Takes all coins in " + p + "'s wallet, checks that it's at 0, then pays everyone online with one /wildcard"
                        + "\nClick: shows the amounts and asks first"));
        entries.gap();
        entries.add(senior(ask("Take 25%", "iron_nugget", Tone.STRONG, "/economy tax " + p + " 25")));
        entries.add(senior(ask("Take 50%", "copper_ingot", Tone.STRONG, "/economy tax " + p + " 50")));
        entries.add(senior(fill("Give from the bank", "emerald", Tone.GOOD, "/economy pay " + p)));
        entries.add(senior(fill("Lend from the bank", "paper", Tone.PLAIN, "/economy loan " + p)));
        return new Row("Coins", "gold_ingot", Tone.PLAIN, wallet.hover(), wallet.action(), entries.list, false);
    }

    private static Entry senior(Entry entry) {
        return new Entry(entry.label(), entry.icon(), entry.tone(), entry.action(), entry.hover() + "\nSenior Admins only", entry.divider());
    }

    private static Row moreRow(Line line) {
        String p = line.player();
        String time = line.coTime().isBlank() ? "1h" : line.coTime();
        Section entries = new Section();
        if (!line.reply()) entries.add(fill("Message", "writable_book", Tone.PLAIN, "/msg " + p));
        entries.gap();
        entries.add(run("Block changes", "spyglass", "/co l u:" + p + " t:" + time));
        entries.add(ask("Roll back", "clock", Tone.STRONG, "/co rb u:" + p + " t:" + time + " r:#global"));
        entries.add(ask("Put back", "recovery_compass", Tone.GOOD, "/co rs u:" + p + " t:" + time + " r:#global"));
        entries.gap();
        entries.add(run("Premium check", "gold_ingot", "/premium " + p));
        entries.add(ask("Reports done", "paper", Tone.GOOD, "/report handle " + p));
        entries.gap();
        entries.add(ask("No chat reactions", "note_block", Tone.MILD, "/reaction blacklist add " + p));
        entries.add(ask("Allow reactions", "jukebox", Tone.GOOD, "/reaction blacklist remove " + p));
        entries.gap();
        if (line.online()) {
            entries.add(ask("Clear inventory", "lava_bucket", Tone.STRONG, "/clearinventory " + p));
            entries.add(ask("Deop", "stick", Tone.MILD, "/deop " + p));
            entries.add(ask("Undisguise", "leather_helmet", Tone.MILD, "/undisguiseplayer " + p));
        }
        entries.gap();
        entries.add(act("Set as target", "compass", Tone.PLAIN, "target", "Makes " + p + " the player the panel's buttons act on"));
        return new Row("More", "nether_star", Tone.PLAIN, null, null, entries.list, false);
    }

    private static Entry run(String label, String icon, String command) {
        return new Entry(label, icon, Tone.PLAIN, new Action(Kind.RUN, command), command + "\nClick: run", false);
    }

    private static Entry fill(String label, String icon, Tone tone, String command) {
        return new Entry(label, icon, tone, new Action(Kind.FILL, command), command + "\nClick: put in chat", false);
    }

    private static Entry ask(String label, String icon, Tone tone, String command) {
        return new Entry(label, icon, tone, new Action(Kind.ASK, command),
                command + "\nClick: put in chat\nShift+click: run now", false);
    }

    private static Entry copy(String label, String icon, String text) {
        return new Entry(label, icon, Tone.PLAIN, new Action(Kind.COPY, text), text, false);
    }

    private static Entry act(String label, String icon, Tone tone, String name, String hover) {
        return new Entry(label, icon, tone, new Action(Kind.DO, name), hover, false);
    }

    /** Entries in sections: the first one after a gap starts a new section. */
    private static final class Section {
        final List<Entry> list = new ArrayList<>();
        private boolean gap;

        void gap() {
            gap = !list.isEmpty();
        }

        void add(Entry entry) {
            list.add(gap ? entry.divided() : entry);
            gap = false;
        }
    }
}
