package tfmadminpanel;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What each argument of TotalFreedom's commands takes, checked against the source of TotalFreedomMod (752a69b)
 * and Sundries (35b2790) of 31 December 2026. The server's own suggestions list every entity, player or word that
 * remotely fits; with this only what the command accepts at that spot is offered.
 */
final class CommandArgs {
    enum Kind {
        /** Has to be online, unless the command also takes a name nobody online has. */
        PLAYER,
        /** Has to be offline. */
        OFFLINE,
        /** An admin who is online. */
        ADMIN,
        /** Only the server knows: worlds, titles, homes. Remembered for the next time. */
        LIVE,
        /** Only the server knows, and it changes all the time: banned players, open reports. */
        FRESH,
        /** A name that doesn't exist yet. */
        NEW,
        TEXT, REASON,
        MOB, ENTITY, UNBLOCKED, BLOCKED, GLOBAL, CHUNK,
        BLOCK, ITEM, EFFECT, SOUND, ENCHANT, HELD, LEVEL,
        X, Y, Z, CHUNK_X, CHUNK_Z
    }

    /**
     * One argument: words, or a kind.
     *
     * @param exact   if only these words are accepted here, and not just good examples
     * @param console if the server refuses them in the game, so they must not be offered
     */
    record Token(List<String> words, @Nullable Kind kind, boolean exact, boolean console) {
        boolean endless() {
            return kind == Kind.TEXT || kind == Kind.REASON;
        }
    }

    private record Command(String name, List<String> flags, List<List<Token>> usages) {
    }

    /**
     * @param tokens what can go here, empty after the last argument
     * @param flags  flags that can still follow. The server takes them right after the command and in one order only.
     * @param before the arguments before this one, without flags
     * @param key    where what the server answers is remembered
     * @param leads  words that can go here and are followed by a player, for a name typed too early
     */
    record Spot(List<Token> tokens, List<String> flags, String command, List<String> before, String key, List<String> leads) {
        boolean has(Kind kind) {
            return tokens.stream().anyMatch(token -> token.kind() == kind);
        }

        /** If the server only takes this word from its console. */
        boolean refused(String word) {
            return tokens.stream().anyMatch(token -> token.console() && token.words().stream().anyMatch(word::equalsIgnoreCase));
        }
    }

    /**
     * Names | flags in the server's order | usages. In usages, a/b are the only words accepted, {a,b} are examples or
     * have other spellings, !a/b only work from the console, and &lt;kind> is one of {@link Kind}. A command without
     * usages takes nothing, or only works from the console.
     */
    private static final String TABLE = """
            moblimiter || limit {50,100,200,500,1000,2000}; block <unblocked>; allow <blocked>; chunk <entity> {1,2,5,10,25,50}; global <entity> {5,10,25,50,100,500}; clearchunk <chunk>; clearglobal <global>; true/false
            spawnmob || <mob> {1,2,3,5,10}
            mobpurge mp || <live> {200,500,1000}; <live> <chunk_x> <chunk_z> {200,500,1000}
            entitywipe ew rd || <live>
            aeclear aec ||
            purgeall ||

            adminchat o ac || <text>
            announce || <text>
            say || <text>
            rawsay || <text>
            consolesay csay ||
            chat c fuckofcom || <text>
            gchat || <player> <text>
            gcmd || <player> <new>
            msg tell t w m pm whisper || <player> <text>; Console <text>
            r reply || <text>
            rtoggle ||
            mail email || send <player> <text>; read {1,2,3}; clear {1,2,3}; sendall <text>
            msgtoggle || <player>
            cleanchat cc clearchat ||
            joinmessages jlm togglejoinmessages ||

            ban gtfo | -s -nrb | <player> <reason>
            tempban tban noob | -s -rb -b | <player> {30s,5m,15m,30m,1h,6h,12h,24h} <reason>
            kick k | -s | <player> <reason>
            banip || <player> <reason>
            banname || <player> <reason>
            unban | -s -r | <fresh>
            unbanip || <new>
            baninfo checkban || <fresh>
            banlist || purge
            permban ||
            permbanlist pbanlist || {1,2,3}
            stfu mute || <player> <reason>; list/all/purge
            lockup || <player>; off <fresh>; list/all/purge
            freeze fr || <player> {on,off}; on/off/purge
            cage || <player> <block> <block>; -s <player>; purge
            blockcmd blockcommands blockcommand bc bcmd || <player>; -a/purge
            warn || <player> <reason>
            smite || <player> <reason>
            strikes strike || add <player>; remove <player>; clear <player>; purge
            punishmenthistory ph || <player> {1,2,3}; revoke <new>
            report || <player> <reason>; list <fresh> {1,2,3}; handle <fresh>
            findip ips ip || <player>
            alts || player <player>; ip <new>
            premium prem || <player>
            crash fuckup || <player> {PARTICLES,DECIMATOR,SILENT_BUT_DEADLY,METEOR_VILLAGER_CRASH,WORLDLOCK}
            deop || <player>
            doom ||
            autoclear || <player>
            autotp || <player>
            shush shdwo || <player>
            orbit || <player>
            deafen || <player>

            cmdspy commandspy cspy || ops/admins/all/off; sound <sound>; regex clear; regex <new>
            signspy sspy || ops/admins/all/off
            bookspy bspy || ops/admins/all/off
            potionspy potspy || ops/admins/all/off
            invis || clear

            ro || <block> {50,25,10,100} <player>
            whohas wh | -clear | <item>
            restrictblock rb || block <block>; remove <live>; on/off/clear
            protectarea protectregion protect || list/clear; create <new>; info <live>; update <live>; delete <live>; flags <live>; addmember/removemember/addowner/removeowner <live> <player>; flag <live> build/block-break/block-place/interact/player-damage/block-potions/block-items allow/deny; flag <live> command-on-entry/command-on-exit/blocked-cmds <new>
            settings toggle set tfset || <setting>; toggle <setting>; set <setting> true/false; set explosives {4,8,12,25}; set explosives true/false; set nonuke {10,20,30} {50,100,200}; set nonuke true/false
            whitelist || on/off/list/count/addall; add <player>; remove <fresh>; !purge
            saconfig || list/reload; info <admin>; !setrank/add/remove/rekey/clean
            myadmin || clearips/clearlogin; setlogin <text>; display {auto,rank}; display <live>
            manageworld mw worlds tfw tfworlds || time <live> {day,sunset,midnight,sunrise}; weather <live> off/rain/storm; guest add <live> <player>; guest remove <live> <player>; guest list <live>; guest purge <live>; !wipe
            disguisetoggle dtoggle ||
            undisguiseall uall ||
            plugincontrol plc ||
            rankconfig rankconf rankcfg ||
            sshtotp ||
            stop ||
            wipeuserdata ||
            sqlstatus ||
            link ||
            totalfreedommod tfm || reload
            fuckoff || on {25,10,50}; off

            nickname nick || clear <player>; clean/clearall/off; set <player> <text>; <text>
            nicknyan || off; <new>
            tag || set -s <text>; set <text>; off/list/clearall; clear <player>
            title titles || list; of <player>; info <live>; !grant/revoke/set/remove
            realname || <fresh>
            rank || <player>
            op || <player>
            opall | -c -s |
            ops ||
            list who | -a -i -f |
            playtime || <player>
            attributelist ||
            admininfo si ai staffinfo ||
            enchant || add <enchant> <level>; remove <held>; list/addall/reset
            potion || add <effect> {600,1200,6000,12000,100000} {0,1,2,4,9,255} <player>; remove <effect> <player>; clear <player>; list/clearall
            reaction || toggle sound/title_bar; blacklist add <player>; blacklist remove <fresh>; blacklist list
            creative gmc || <player>; -a
            survival gms || <player>; -a
            adventure gma || <player>; -a
            spectator gmsp || <player>; -a
            gamemode gm || creative/survival/adventure/spectator/c/s/a/sp <player>; creative/survival/adventure/spectator/c/s/a/sp -a

            expel || {20,10,50,100} {5,1,10,100}
            jumppads launchpads jp || on/off/info; mode {normal,both,off}; strength {1,2,3,5,10}
            landmine || {2,3,4,5,6}; list
            mp44 || draw/sling
            trail || {on,off}
            cake ||
            cookie ||
            hack ||

            shop ||
            coinflip || heads/tails {10,50,100,500,1000}
            wallet bal balance || <player>
            pay || <player> {10,50,100,500,1000}
            baltop || {1,2,3}
            bank || deposit {100,500,1000}; withdraw {100,500,1000}; save {100,500,1000}; unsave {100,500,1000}; repay {100,500,1000}; donate {100,500,1000}; loan
            economy eco || info <player>; pay <player> {100,1000,10000}; loan <player> {100,1000,10000} {0,5,10,25} daily/weekly/biweekly/monthly/quarterly/semiannual/annual {1,4,12,52}; tax <player> {5,10,25}; mint {100,1000,5000}; apy {0,1,2,5,10,100,1000}
            gravitygun || optin/optout; release <player>
            portalgun || menu; mode any/restrictive
            loginmessages ||
            grapplinghook ||
            chickenlauncher ||
            paintbomb ||
            fireball ||
            rideablepearl ||
            torrentwhistle ||
            architectsruler ||
            discoarmour ||

            spawn || <player>
            localspawn worldspawn gotospawn ||
            setspawn ||
            worldtp wtp tpw tpworld world || <live>
            tp teleport tp2p tpo || <player> <player>
            tphere s tpohere || <player>
            tpoffline otp offlinetp tpoff || <offline>
            tppos || <x> <y> <z>
            tpa call tpask || <player>
            tpahere || <player>
            tpacancel || <player>
            tpaccept tpyes || <fresh>
            tpdeny tpno || <fresh>
            tpauto ||
            tptoggle || <player>
            tpr tprandom rtp ||
            top ||
            back return || <player>
            home || <live> <live>
            homes || <player>
            sethome createhome || <live>
            delhome remhome rmhome || <live> <live>
            warp || <live>
            warps || {1,2,3}
            setwarp createwarp || <new>
            delwarp remwarp rmwarp || <live>
            kit || <live> <player>
            kits || {1,2,3}
            showkit kitpreview preview kitshow || <live>
            createkit kitcreate createk kc ck || <new>
            delkit remkit rmkit deletekit || <live>
            afk away || <player>
            suicide ||
            feed eat || <player>
            heal || <player>
            fly || <player>
            god godmode tgm || <player>
            flyspeed fspeed || {1,2,3,4,5,6,7,8,9,10,0} <player>
            walkspeed wspeed || {1,2,3,4,5,6,7,8,9,10,0} <player>
            speed speednt || {1,2,3,4,5,6,7,8,9,10,0} <player>
            ptime playertime || {day,noon,sunset,night,midnight,sunrise,6pm,reset,get} <player>
            pweather playerweather || {sun,storm,reset,get} <player>
            repair fix || hand/all
            loom || -a
            anvil ||
            cartography cartographytable ||
            disposal trash ||
            grindstone ||
            smithing smithingtable ||
            workbench craft wb ||
            vanish v || -s
            whois || <player>
            seen || <player>
            invsee || <player>
            enderchest ec echest endersee || <player>
            clearinventory ci clear clean clearinvent || all; <player>
            broadcast bcast || <text>
            me action describe || <text>
            ignore || <player>
            ping pong echo || <text>
            info || {rules,discord,vote,forum}
            rules ||
            discord ||
            vote ||
            forum ||
            tps lagcheck lagsource ||
            radar near nearby || {200,100,50,25}
            getpos coords position whereami || <player>
            compass direction ||
            depth height ||
            jump j ||
            bottom ||
            item i || <item> {1,16,32,64}
            itemname iname itemrename irename || <text>
            itemlore lore ilore || add <text>; set {1,2,3} <text>; clear
            book || title <text>; author <text>
            hat || remove
            more || {1,16,32,64}
            skull head || <player>
            exp xp || set {0,100,1000,30L,100L} <player>; give {100,1000,30L,100L} <player>; take {100,1000,30L,100L} <player>; reset <player>; <player>
            powertoollist ptlist ||
            powertooltoggle ptt pttoggle ||
            sundries tfs || reload; !import
            """;

    /** /settings names, in the short spelling. Admin mode and lockdown only work from the console. */
    private static final List<String> SETTINGS = List.of("fireplace", "lavaplace", "waterplace", "signplace", "firespread", "fluidspread", "lavadmg",
            "fallingblocks", "fallingsigns", "redstone", "entitywipe", "explosives", "nonuke", "petprotect", "requiremovement", "autoclear", "autotp");

    /**
     * What every word, flag and useful value does. A line without " = " names the commands the lines after it are for.
     * In front of " = " are the words up to the option, where a/b stands for both and * for any value. The command list
     * shows all of it but the lines with ~, which are values. Lines with &lt;...> or [...] are only for that list.
     */
    private static final String NOTES_TABLE = """
            moblimiter
              true/false = turn the limiter on or off. On and off don't work here
              limit = most mobs in each world, 1 to 2000
              block = stop a mob from spawning
              allow = let a blocked mob spawn again
              chunk = limit one entity type per chunk
              global = limit one entity type on the whole server
              clearchunk = remove a chunk limit
              clearglobal = remove a server limit
              ~limit 2000 = the most
            spawnmob
              [amount] = 1 to 10
              ~* 10 = the most
            mobpurge
              [world] = only there. Without it, everywhere
              [chunkX chunkZ] = only in that chunk
              [batchSize] = mobs removed per tick, 10 to 1000, normally 200
              ~* 200 = mobs per tick, the default
              ~* 1000 = mobs per tick, the most
              ~* * * 200 = mobs per tick, the default
              ~* * * 1000 = mobs per tick, the most
            entitywipe
              [world] = only there. Without it, everywhere
            mail
              read = your inbox, or a page of it
              send = write to a player, also while they're offline. Up to 256 characters
              clear = delete everything, or only the mail with this number
              sendall = write to everyone who joined in the last 30 days. Admins only
            msg
              ~Console = the server's console
            ban
              -s = quietly, without telling everyone
              -nrb = keep their builds. Normally they're rolled back, unless it's another admin who's online
            tempban
              -s = quietly, without telling everyone
              -rb = also roll back what they did, unless it's another admin who's online
              -b = kick and ban, instead of keeping them locked away on the server. Admins are always kicked
              [duration] = 30s, 5m, 1h and so on, up to 24h. Normally 5 minutes
              ~* 5m = the default
              ~* 24h = the most
            kick
              -s = quietly, without telling everyone
            banip
              <player|ip> = all known IPs of a player, or one IP, for 24 hours
            unban
              -s = quietly, without telling everyone
              -r = also put back what the ban rolled back
            banlist
              purge = remove every ban. Senior admins only
            permban
              add = ban a name forever, and IPs after it. Console only
              ip = ban an IP or a range forever. Console only
              remove/delete = take such a ban back. Console only
              reload = read the list again. Console only
            stfu
              <player> = mute them, or unmute them
              list = who is muted
              all = mute everyone but admins
              purge = unmute everyone
            lockup
              <player> = mute, blind, freeze and block commands for 24 hours, for everyone on their IP
              off = let a player or an IP go
              list = who is locked up, and for how long
              all = lock up everyone but admins
              purge = let everyone go
            freeze
              <player> = freeze them, or let them go. Add on or off to be sure
              on/off = freeze everyone but admins, or stop it
              purge = unfreeze everyone, also those frozen one by one
              ~* on = freeze them
              ~* off = let them go
            cage
              <player> = cage them, or let them out
              [outer inner] = the blocks of the walls and the inside, normally glass and air
              -s = let them out, whatever they're in
              purge = let everyone out
            blockcmd
              <player> = block their commands, or allow them again
              -a = block the commands of everyone but admins
              purge = allow everyone's commands again
            strikes
              add/remove = one strike more or less, 0 to 3
              clear = back to 0 strikes
              purge = back to 0 for everyone
            punishmenthistory
              <player|ip> = opens the book
              revoke = take a punishment back by its number. Senior admins only
            report
              <player> = tell the admins about them, with a reason
              list = open reports, of everyone or one player. Admins only
              handle = mark the reports about a player as done. Admins only
            alts
              player = other accounts on the same IPs, by name or UUID
              ip = accounts that used this IP
            crash
              [method] = without one, all of them one after the other
              ~* PARTICLES = 2 billion particles at once
              ~* DECIMATOR = a text that grows without end
              ~* SILENT_BUT_DEADLY = fills their memory with maps
              ~* METEOR_VILLAGER_CRASH = only for some versions of Meteor Client
              ~* WORLDLOCK = fake worlds, for 2 minutes
            autoclear
              <player> = on or off, also while they're offline
            autotp
              <player> = on or off, also while they're offline
            deafen
              [player] = only them. Without a name, everyone
            cmdspy
              ops = only players who aren't admins
              admins = only admins
              all = everyone
              off = stop it
              sound = the sound for commands that match your pattern
              regex = alert you when a command matches this pattern
              regex clear = no pattern anymore
            signspy bookspy potionspy
              ops = only players who aren't admins
              admins = only admins
              all = everyone
              off = stop it
            invis
              clear = make everyone visible again but admins
            ro
              <block> = one block, or several with commas
              [radius] = blocks around each player, 1 to 100, normally 50
              [player] = only around them. Without a name, everyone
              ~* 50 = radius, the default
              ~* 100 = radius, the most
            whohas
              -clear = also delete the item from everyone who has it
            restrictblock
              on/off = turn all of it on or off
              block = nobody can place this block, admins included
              remove = allow this block again
              clear = allow all blocks again
            protectarea
              list = all protected areas
              create = protect what you selected with WorldEdit
              info = where an area is, its owners, members and flags. Without a name, the one you're in
              update = move an area to what you selected now
              delete = stop protecting an area
              clear = delete all of them
              addmember/removemember = a player who can build there, or not anymore. Admins and the area's owners only
              addowner/removeowner = a player who can build there and choose who else can. Admins and the area's owners only
              flags = everything that's set for an area
              ~flag = what players can do in an area, and its commands
              flag <area> <flag> allow/deny = what players can do there. Without a value, it's back to normal
              flag <area> command-on-entry/command-on-exit <command> = each player runs it when they come in or leave, admins don't. More than one works
              flag <area> blocked-cmds <command> = only admins can use this command there
              flag <area> <one of these three> list = its commands
              flag <area> <one of these three> remove = take one away: by its number, or for blocked-cmds by the command
              ~flag * build = everything that has no flag of its own
              ~flag * block-break = break blocks
              ~flag * block-place = place blocks. Also stops what grows, flows, burns or falls
              ~flag * interact = use items on blocks, buckets, signs, fire, item frames, boats
              ~flag * player-damage = if players can be hurt there
              ~flag * block-potions = if thrown potions work on players there
              ~flag * block-items = if items can be picked up there
              ~flag * command-on-entry = each player runs it when they come in. <player> becomes their name
              ~flag * command-on-exit = each player runs it when they leave. <player> becomes their name
              ~flag * blocked-cmds = commands only admins can use there
              ~flag * build/block-break/block-place/interact allow = everyone can
              ~flag * build/block-break/block-place/interact deny = only admins can, not even the owners
              ~flag * player-damage allow = they can
              ~flag * player-damage deny = nobody gets hurt
              ~flag * block-potions allow = they work
              ~flag * block-potions deny = they do nothing
              ~flag * block-items allow = they can
              ~flag * block-items deny = only by admins
            settings
              toggle = switch it on or off
              set = choose true, false or a number
              <setting> = alone, it only shows how it's set now
              set explosives <radius> = 1 to 25 blocks, normally 4
              set nonuke <range> <count> = how many broken blocks in that range count as nuking, normally 10 and 100
              ~fireplace = players can place fire
              ~lavaplace = players can place lava
              ~waterplace = players can place water
              ~signplace = players can place signs
              ~firespread = fire spreads
              ~fluidspread = water and lava flow
              ~lavadmg = lava hurts
              ~fallingblocks = sand and such fall
              ~fallingsigns = signs break when their block is gone
              ~redstone = redstone works
              ~entitywipe = dropped items are cleared by themselves
              ~explosives = things explode, up to this radius
              ~nonuke = catches players who break too many blocks at once
              ~petprotect = tamed pets can't be killed
              ~requiremovement = players have to move before they can chat after joining
              ~autoclear = players join with an empty inventory
              ~autotp = players are moved to a random place when they join
              ~set */explosives/nonuke true = on
              ~set */explosives/nonuke false = off
              ~set explosives 4 = radius, the default
              ~set explosives 25 = radius, the most
              ~set nonuke 10 = range, the default
              ~set nonuke * 100 = broken blocks, the default
            whitelist
              list = who is on it
              count = how many are on it
              on/off = only let players join who are on it, or everyone. Admins only
              add/remove = put a player on it or take them off. Admins only
              addall = put everyone online on it. Admins only
              purge = empty it. Console only
            saconfig
              list = all admins
              info = what the server knows about an admin
              reload = read the list again
              add/remove/setrank/rekey/clean = change the list. Console only
            myadmin
              clearips = trust only the IP you're on now
              setlogin = the message everyone sees when you join
              clearlogin = back to the normal message
              display = what's in front of your name
              ~display auto = the server chooses
              ~display rank = your rank, not a title
            manageworld
              guest add/remove = let a player build there, or stop it
              guest list = who can build there
              guest purge = remove all guests of a world
              time = set the time of a world
              weather = set the weather of a world
              wipe = make the world new. Kicks everyone and stops the server. Console only
              ~guest = who can build in a world
              ~weather * off = clear
              ~weather * rain = rain
              ~weather * storm = rain and thunder
              ~time * sunrise = the start of the day
              ~time * day = noon
              ~time * sunset = the start of the evening
              ~time * midnight = the middle of the night
            totalfreedommod sundries
              reload = read its settings again. Admins only
            sundries
              import = copy the data of Essentials. Console only
            fuckoff
              on = push everyone near you away. Radius 1 to 50, normally 25
              off = stop it
              ~on 25 = radius, the default
              ~on 50 = radius, the most
            nickname
              <nick> = your new nickname, up to 30 characters, with colors
              set = give a player a nickname. Admins only
              clear = remove yours, or a player's
              off = remove yours
              clean = take black, slanted, crossed-out, underlined and scrambled text out of everyone's. Admins only
              clearall = remove everyone's. Admins only
            nicknyan
              <nick> = your nickname in rainbow colors
              off = remove it
            tag
              set = the tag in front of your name, up to 20 characters
              set -s = keep it after you leave
              list = the tags of everyone online
              off = remove yours
              clear = remove a player's. Admins only
              clearall = remove everyone's. Admins only
            title
              list = all titles
              info = what a title looks like and what it allows
              of = the titles of a player
              grant/revoke/set/remove = change titles. Console only
            opall
              -c = also put everyone in creative
              -s = also put everyone in survival
            list
              -a = only admins
              -i = only impostors
              -f = only famous players
            enchant
              list = what fits the item you hold
              add = add one, up to the level the game allows
              remove = take one off
              addall = everything that fits, at the highest level
              reset = take all of them off
            potion
              add = effect, ticks (20 are a second), strength (0 is level 1), and a player if it isn't for you
              remove = take one effect off
              clear = take all effects off you, or off a player
              list = all effects
              clearall = take all effects off everyone. Admins only
              ~add * 600 = 30 seconds
              ~add * 1200 = 1 minute
              ~add * 6000 = 5 minutes
              ~add * 12000 = 10 minutes
              ~add * 100000 = 83 minutes, the most
              ~add * * 0 = level 1
              ~add * * 1 = level 2
              ~add * * 2 = level 3
              ~add * * 4 = level 5
              ~add * * 9 = level 10
              ~add * * 255 = level 256
            reaction
              toggle sound = the sound of chat reactions, on or off
              toggle title_bar = the bar with the time left, on or off
              blacklist add/remove = bar a player from chat reactions, or allow them again. Admins only
              blacklist list = who is barred. Admins only
              ~toggle = switch the sound or the bar on or off
              ~blacklist = players who can't take part. Admins only
            creative survival adventure spectator
              [player] = change theirs. Admins only
              -a = change everyone's. Admins only
            gamemode
              creative/c = build and fly
              survival/s = the normal game
              adventure/a = can't break blocks
              spectator/sp = fly through everything
              ~creative/c/survival/s/adventure/a/spectator/sp -a = for everyone. Admins only
            expel
              [radius] = 1 to 100 blocks, normally 20
              [strength] = 1 to 100, normally 5
              ~20 = radius, the default
              ~100 = radius, the most
              ~* 5 = strength, the default
              ~* 100 = strength, the most
            jumppads
              on/off = turn all of them on or off
              info = how they're set now
              mode = which way they throw you
              strength = how far they throw you, 1 to 10
              ~mode normal = up
              ~mode both = up and sideways
              ~mode off = nowhere
            landmine
              [radius] = 2 to 6 blocks, normally 2
              list = all landmines
              ~2 = radius, the default
              ~6 = radius, the most
            mp44
              draw = get the gun
              sling = put it away
            trail
              on/off = the server has these the wrong way round: off turns it on. Use /trail alone to switch it
              ~on = turns it OFF, the server has it the wrong way round
              ~off = turns it ON, the server has it the wrong way round
            coinflip
              heads/tails = your guess. Right doubles your bet, wrong loses it
              <amount> = your bet. The server has a limit for it, and the bank must have that much
            bank
              deposit = from your wallet to checking
              withdraw = from checking to your wallet
              save = from checking to savings, where it earns the yearly interest (APY)
              unsave = from savings back to checking
              loan = what you borrowed, what's left to pay and when
              repay = pay your loan back early, from checking. Never takes more than you owe
              donate = give coins from checking to the bank. They pay your taxes later, until they're used up
            economy
              info = what a player has in their wallet, checking and savings
              pay = give a player coins from the bank
              loan = lend a player coins from the bank, one loan at a time. They pay it back from checking
              loan <interest%> = 0 to 100, added once to what they owe
              loan <installments> = in how many parts they pay it back, 1 to 100. Each one missed costs 5% more
              tax = take 1 to 100% of a player's wallet and checking for the bank. Savings are safe, and what they donated pays first
              mint = make new coins for the bank, up to 5,000 a day
              apy = the yearly interest on everyone's savings, 0 to 1000%. The bank pays it, and stops when it's empty
              ~loan * * 0 = no interest
              ~loan * * * daily = one part every day
              ~loan * * * weekly = one part every week
              ~loan * * * biweekly = one part every 2 weeks
              ~loan * * * monthly = one part every 30 days
              ~loan * * * quarterly = one part every 90 days
              ~loan * * * semiannual = one part every half year
              ~loan * * * annual = one part every year
              ~mint 5000 = the most in a day
              ~apy 0 = savings earn nothing
              ~apy 1 = 1,000 saved coins earn 10 in a year
              ~apy 2 = 1,000 saved coins earn 20 in a year
              ~apy 5 = 1,000 saved coins earn 50 in a year, about 1 a week
              ~apy 10 = 1,000 saved coins earn 100 in a year, about 2 a week
              ~apy 100 = savings double in a year
              ~apy 1000 = the most. 1,000 saved coins earn about 7 a day
            gravitygun
              optin/optout = let others pick you up, or not
              release = free a player who is held. Admins only
            portalgun
              menu = change its settings in a menu
              mode = where portals can go
              ~mode any = on every block
              ~mode restrictive = only on white blocks
            tp
              <player> = go to them
              [target] = send the first player to the second. Admins only
            tppos
              <x> <y> <z> = in the world you're in
            tpoffline
              <player> = only for players who are offline
            tptoggle msgtoggle back feed heal fly god homes getpos
              [player] = theirs instead of yours. Admins only
            afk
              [player] = mark them instead. Admins only
            home delhome
              <name> = one of your homes
              <player> <name> = one of theirs. Admins only
            kit
              [name] = without one, it lists the kits
              [player] = give it to them. Admins only
            speed walkspeed flyspeed
              <speed> = 0 to 10. 1 is normal
              [player] = change theirs. Admins only
              ~1 = normal
              ~10 = the fastest
              ~0 = can't move
            ptime
              get = what time you see
              reset = the server's time again
              <time> = a word, a clock time such as 6pm, or ticks from 0 to 23999
              ~day = morning, 7:00
              ~noon = 12:00
              ~sunset = 18:00
              ~night = 20:00
              ~midnight = 0:00
              ~sunrise = 5:00
              ~6pm = any hour works, such as 7am
            pweather
              get = what weather you see
              reset = the server's weather again
              sun/storm = only for you
            repair
              hand = the item you hold
              all = everything you carry
            loom
              -a = open one for everyone. Senior admins only
            vanish
              -s = without the fake leave or join message
            seen
              <player> = a name, not an IP
            whois
              <player> = only for players who are online
            enderchest
              [player] = open theirs, also while they're offline. Admins only
            clearinventory
              all = your armor too
              [player] = clear theirs, but not their armor. Admins only
            ignore
              <player> = hide them, or stop it. Without a name, it lists who you ignore
            info
              ~rules = the server's rules
              ~discord = the link to the Discord
              ~vote = where to vote for the server
              ~forum = the link to the forum
            radar
              [radius] = up to 200 blocks, which is the default
              ~200 = the most, and the default
            item
              [amount] = 1 to 64, normally 64
              ~* 64 = the default
            itemname
              [name] = with colors. Without one, the name is removed
            itemlore
              add = a new line at the end, 24 at most
              set = change a line by its number
              clear = remove all lines
            book
              (nothing) = unlock a signed book for editing, or lock it again
              title = change the title, up to 32 characters
              author = change who wrote it. Admins only
            hat
              remove = take it off
            more
              [amount] = how many to add. Without it, fills up to 64
            skull
              [player] = any Minecraft name. Without one, your own
            exp
              <player> = how much they have. Admins only
              set/give/take = points, or levels with an L such as 30L. A player after it is for admins only
              reset = back to 0
              ~set/give/take 30L/100L = levels
            powertool
              [command] = runs when you left-click with the item you hold. Without one, it's removed
            wildcard
              <command> = runs once for every player online
              ? = becomes their name
            plugincontrol
              list = all plugins
              enable/disable/reload = turn one on, off, or load it again
            rankconfig
              list/create/edit/delete/set/setrank/reload/save = change the ranks. Console only
            """;

    /** By command and the words up to the option. */
    private static final Map<String, String> NOTES = new HashMap<>();
    /** By command, for the command list. */
    private static final Map<String, List<String>> HELP = new HashMap<>();
    private static final Map<String, Command> COMMANDS = new HashMap<>();

    static {
        List<String> commands = List.of();
        for (String line : NOTES_TABLE.split("\n")) {
            int split = line.indexOf(" = ");
            if (split < 0) {
                commands = words(line);
                continue;
            }
            boolean value = line.strip().startsWith("~");
            String option = line.substring(0, split).strip().substring(value ? 1 : 0), note = line.substring(split + 3).strip();
            for (String command : commands) {
                if (!value) HELP.computeIfAbsent(command, key -> new ArrayList<>()).add(option.replace("/", " | ") + " : " + note);
                List<String> paths = List.of(command);
                for (String word : words(option)) {
                    List<String> before = paths;
                    paths = List.of(word.split("/")).stream().flatMap(one -> before.stream().map(path -> path + " " + one)).toList();
                }
                for (String path : paths) NOTES.put(path, note);
                if (command.equals("settings") && SETTINGS.contains(option)) {
                    NOTES.put("settings toggle " + option, note);
                    NOTES.put("settings set " + option, note);
                }
            }
        }
        for (String line : TABLE.split("\n")) {
            if (line.isBlank()) continue;
            String[] parts = line.split("\\|", 3);
            List<String> names = words(parts[0]);
            List<List<Token>> usages = new ArrayList<>();
            for (String usage : parts[2].split(";")) {
                if (!usage.isBlank()) usages.add(words(usage).stream().map(CommandArgs::token).toList());
            }
            Command command = new Command(names.getFirst(), words(parts[1]), usages);
            for (String name : names) COMMANDS.put(name, command);
        }
    }

    private CommandArgs() {
    }

    private static List<String> words(String text) {
        return text.isBlank() ? List.of() : List.of(text.trim().split("\\s+"));
    }

    private static Token token(String text) {
        if (text.equals("<setting>")) return new Token(SETTINGS, null, false, false);
        String inside = text.substring(1, Math.max(1, text.length() - 1));
        if (text.startsWith("<")) return new Token(List.of(), Kind.valueOf(inside.toUpperCase(Locale.ROOT)), false, false);
        if (text.startsWith("{")) return new Token(List.of(inside.split(",")), null, false, false);
        if (text.startsWith("!")) return new Token(List.of(text.substring(1).split("/")), null, true, true);
        return new Token(List.of(text.split("/")), null, true, false);
    }

    /** If the table has this command, by its name or an alias. */
    static boolean knows(String name) {
        return COMMANDS.containsKey(name.toLowerCase(Locale.ROOT));
    }

    /**
     * @param line the command up to the cursor
     * @return the argument being typed, or null if the command isn't one of TotalFreedom's
     */
    static @Nullable Spot at(String line) {
        String[] words = (line.startsWith("/") ? line.substring(1) : line).split(" ", -1);
        if (words.length < 2) return null;
        String name = words[0].toLowerCase(Locale.ROOT);
        int colon = name.indexOf(':');
        // /minecraft:tp and such are different commands.
        if (colon >= 0 && !Set.of("totalfreedommod", "sundries").contains(name.substring(0, colon))) return null;
        Command command = COMMANDS.get(name.substring(colon + 1));
        if (command == null) return null;

        List<String> flags = command.flags();
        List<String> before = new ArrayList<>();
        for (int i = 1; i < words.length - 1; i++) {
            String word = words[i].toLowerCase(Locale.ROOT);
            int flag = before.isEmpty() ? flags.indexOf(word) : -1;
            if (flag >= 0) {
                flags = flags.subList(flag + 1, flags.size());
            } else if (before.isEmpty() && command.flags().contains(word)) {
                // Twice or in the wrong order: the server would take it for a player's name.
                return new Spot(List.of(), List.of(), command.name(), List.of(word), command.name(), List.of());
            } else {
                before.add(word);
            }
        }
        if (!before.isEmpty()) flags = List.of();

        List<List<Token>> usages = command.usages();
        // Listed as taking nothing: if the server has something to offer here, it's newer than the table.
        if (usages.isEmpty()) return null;
        StringBuilder key = new StringBuilder(command.name());
        for (int i = 0; i < before.size(); i++) {
            int at = i;
            String word = before.get(i);
            List<Token> endless = usages.stream().filter(usage -> usage.size() > at && usage.get(at).endless()).map(usage -> usage.get(at)).toList();
            List<List<Token>> exact = usages.stream().filter(usage -> usage.size() > at && usage.get(at).exact() && usage.get(at).words().stream().anyMatch(word::equalsIgnoreCase)).toList();
            if (exact.isEmpty() && !endless.isEmpty()) return new Spot(endless, List.of(), command.name(), before, key.toString(), List.of());
            // "/freeze on" is the word, not a player called on.
            List<List<Token>> next = !exact.isEmpty() ? exact : usages.stream().filter(usage -> usage.size() > at && !usage.get(at).exact()).toList();
            // A word the table doesn't have, such as a subcommand added to the server since: leave it to the server.
            if (next.isEmpty() && usages.stream().anyMatch(usage -> usage.size() > at)) return null;
            usages = next;
            key.append(' ').append(exact.isEmpty() ? "*" : word);
        }
        int at = before.size();
        List<Token> tokens = new ArrayList<>();
        List<String> leads = new ArrayList<>();
        for (List<Token> usage : usages) {
            if (usage.size() <= at) continue;
            Token token = usage.get(at);
            if (!tokens.contains(token)) tokens.add(token);
            if (token.exact() && usage.size() > at + 1 && usage.get(at + 1).kind() == Kind.PLAYER) leads.addAll(token.words());
        }
        // The duration can be left out.
        if (command.name().equals("tempban") && at == 1) tokens.add(new Token(List.of(), Kind.REASON, false, false));
        return new Spot(tokens, List.copyOf(flags), command.name(), before, key.toString(), leads);
    }

    static @Nullable String note(Spot spot, String option) {
        return NOTES.get(spot.key() + " " + option);
    }

    /**
     * What each word, flag and argument of a command does.
     *
     * @param entry the command's name, or one with its subcommand such as "report list"
     */
    static List<String> help(String entry) {
        String[] parts = entry.split(" ", 2);
        Command command = COMMANDS.get(parts[0]);
        List<String> help = HELP.getOrDefault(command == null ? parts[0] : command.name(), List.of());
        return parts.length == 1 ? help : help.stream().filter(line -> line.startsWith(parts[1])).toList();
    }
}
