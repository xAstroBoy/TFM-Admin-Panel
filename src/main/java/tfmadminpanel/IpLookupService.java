package tfmadminpanel;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import tfmadminpanel.compat.LoaderPlatform;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Public no-key IP intelligence lookup using ip-api.com + proxycheck.io (with caching),
 * plus clickable links to IPLocation.net, IPInfo, Scamalytics, and AbuseIPDB.
 */
public final class IpLookupService {
    public record IpReport(
            String ip,
            String country,
            String countryCode,
            String region,
            String city,
            String isp,
            String org,
            String asn,
            boolean proxy,
            boolean hosting,
            boolean mobile,
            String proxyType,
            String vpnOperator,
            int riskScore
    ) {
        public boolean isSus() {
            return proxy || hosting || riskScore >= 50 || (vpnOperator != null && !vpnOperator.isBlank());
        }
    }

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private static final Map<String, IpReport> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();

    // Pending player -> IP resolution (when user clicks "Check IP Sus" on a player whose IP isn't cached yet)
    private static String pendingPlayer = null;
    private static long pendingStartMs = 0L;
    private static final LinkedHashSet<String> pendingIps = new LinkedHashSet<>();

    private IpLookupService() {
    }

    public static void register() {
        LoaderPlatform.onGameMessage((message, overlay) -> {
            if (overlay || message == null) return;
            String clean = IntelStore.stripNoise(message.getString()).trim();
            if (clean.isEmpty()) return;
            handlePendingLine(clean);
        });
    }

    /** Looks up a single IPv4 address (or strips /24 wildcards like 1.2.3.* -> 1.2.3.1). */
    public static void lookupIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) return;
        String ip = normalizeIp(rawIp);
        if (ip == null) {
            sendClientMsg(Component.literal("[IP Lookup] Invalid IP: " + rawIp).withStyle(ChatFormatting.RED));
            return;
        }

        IpReport cached = CACHE.get(ip);
        if (cached != null) {
            displayReport(cached);
            return;
        }

        if (!IN_FLIGHT.add(ip)) return;
        sendClientMsg(Component.literal("[IP Lookup] Checking " + ip + "...").withStyle(ChatFormatting.GRAY));

        CompletableFuture.supplyAsync(() -> fetchReport(ip))
                .whenComplete((report, err) -> {
                    IN_FLIGHT.remove(ip);
                    if (err != null || report == null) {
                        sendClientMsg(Component.literal("[IP Lookup] Lookup failed for " + ip + " (API unreachable or rate-limited)")
                                .withStyle(ChatFormatting.RED));
                        return;
                    }
                    CACHE.put(ip, report);
                    displayReport(report);
                });
    }

    /** Looks up an IP directly, or resolves all IPs for a player (/ips if online, /seen if offline) and checks each. */
    public static void lookupPlayerOrIp(String target) {
        if (target == null || target.isBlank()) return;
        String clean = target.trim();
        if (IntelStore.isValidIpOrWildcard(clean)) {
            lookupIp(clean);
            return;
        }

        List<String> cached = IntelStore.ipsFor(clean);
        if (!cached.isEmpty()) {
            for (String ip : cached) {
                lookupIp(ip);
            }
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) return;

        synchronized (IpLookupService.class) {
            pendingPlayer = clean;
            pendingStartMs = System.currentTimeMillis();
            pendingIps.clear();
        }

        boolean online = isOnline(mc, clean);
        mc.getConnection().sendCommand((online ? "ips " : "seen ") + clean);
    }

    /** Opens IPLocation.net in the system browser for the given IP. */
    public static void openIpLocation(String rawIp) {
        String ip = normalizeIp(rawIp);
        if (ip == null) return;
        String url = "https://www.iplocation.net/ip-lookup?query=" + ip;
        try {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win")) {
                new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
            } else if (os.contains("mac")) {
                new ProcessBuilder("open", url).start();
            } else {
                new ProcessBuilder("xdg-open", url).start();
            }
        } catch (Exception e) {
            TfmAdminPanel.LOGGER.warn("Failed to open IPLocation URL for {}", ip, e);
        }
    }

    private static synchronized void handlePendingLine(String clean) {
        if (pendingPlayer == null) return;
        if (System.currentTimeMillis() - pendingStartMs > 6000L) {
            pendingPlayer = null;
            pendingIps.clear();
            return;
        }

        List<String> ips = IntelStore.extractAllIpsFromLine(clean);
        if (ips.isEmpty()) return;

        // Only trigger on /ips or /seen IP lines
        String lower = clean.toLowerCase(Locale.ROOT);
        if (lower.contains("ip(s):") || lower.contains("ip address:") || lower.startsWith("- ip")) {
            for (String ip : ips) {
                if (pendingIps.add(ip)) {
                    lookupIp(ip);
                }
            }
            if (lower.contains("ip(s):") || lower.contains("ip address:")) {
                pendingPlayer = null;
            }
        }
    }

    private static IpReport fetchReport(String ip) {
        String country = "", countryCode = "", region = "", city = "", isp = "", org = "", asn = "";
        boolean proxy = false, hosting = false, mobile = false;
        String proxyType = "", vpnOperator = "";
        int riskScore = -1;
        boolean gotAny = false;

        // 1) ip-api.com (fast, no key, reliable proxy + hosting + mobile + ISP/ASN)
        try {
            String url = "http://ip-api.com/json/" + ip
                    + "?fields=status,country,countryCode,regionName,city,isp,org,as,mobile,proxy,hosting,query";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("User-Agent", "TFM-Admin-Panel/1.0")
                    .GET().build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonObject obj = JsonParser.parseString(resp.body()).getAsJsonObject();
                if ("success".equalsIgnoreCase(str(obj, "status"))) {
                    gotAny = true;
                    country = str(obj, "country");
                    countryCode = str(obj, "countryCode");
                    region = str(obj, "regionName");
                    city = str(obj, "city");
                    isp = str(obj, "isp");
                    org = str(obj, "org");
                    asn = str(obj, "as");
                    proxy = bool(obj, "proxy");
                    hosting = bool(obj, "hosting");
                    mobile = bool(obj, "mobile");
                }
            }
        } catch (Exception ignored) {
        }

        // 2) proxycheck.io (no key, gives risk 0-100, type=VPN/Proxy/Hosting, and exact VPN operator name!)
        try {
            String url = "https://proxycheck.io/v2/" + ip + "?vpn=1&asn=1&risk=1";
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(5))
                    .header("User-Agent", "TFM-Admin-Panel/1.0")
                    .GET().build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                JsonObject root = JsonParser.parseString(resp.body()).getAsJsonObject();
                if ("ok".equalsIgnoreCase(str(root, "status")) && root.has(ip) && root.get(ip).isJsonObject()) {
                    gotAny = true;
                    JsonObject info = root.getAsJsonObject(ip);
                    if (country.isEmpty()) country = str(info, "country");
                    if (countryCode.isEmpty()) countryCode = str(info, "isocode");
                    if (region.isEmpty()) region = str(info, "region");
                    if (city.isEmpty()) city = str(info, "city");
                    if (isp.isEmpty()) isp = str(info, "provider");
                    if (org.isEmpty()) org = str(info, "organisation");
                    if (asn.isEmpty()) asn = str(info, "asn");

                    if ("yes".equalsIgnoreCase(str(info, "proxy"))) proxy = true;
                    proxyType = str(info, "type");
                    if (proxyType.equalsIgnoreCase("Hosting") || proxyType.equalsIgnoreCase("Compromised Server")) {
                        hosting = true;
                    }
                    if (info.has("risk") && info.get("risk").isJsonPrimitive()) {
                        try {
                            riskScore = info.get("risk").getAsInt();
                        } catch (Exception ignored) {
                        }
                    }
                    if (info.has("operator") && info.get("operator").isJsonObject()) {
                        vpnOperator = str(info.getAsJsonObject("operator"), "name");
                    }
                }
            }
        } catch (Exception ignored) {
        }

        if (!gotAny) return null;
        return new IpReport(ip, country, countryCode, region, city, isp, org, asn,
                proxy, hosting, mobile, proxyType, vpnOperator, riskScore);
    }

    private static void displayReport(IpReport r) {
        List<String> flags = new java.util.ArrayList<>();
        ChatFormatting tagColor = ChatFormatting.GREEN;

        if (r.vpnOperator() != null && !r.vpnOperator().isBlank()) {
            flags.add((r.proxyType().isBlank() ? "VPN" : r.proxyType()) + ": " + r.vpnOperator());
            tagColor = ChatFormatting.RED;
        } else if (r.proxy()) {
            flags.add(r.proxyType().isBlank() ? "Proxy/VPN" : r.proxyType());
            tagColor = ChatFormatting.RED;
        }
        if (r.hosting()) {
            flags.add("Hosting/Datacenter");
            if (tagColor == ChatFormatting.GREEN) tagColor = ChatFormatting.GOLD;
        }
        if (r.mobile()) {
            flags.add("Mobile");
            if (tagColor == ChatFormatting.GREEN) tagColor = ChatFormatting.AQUA;
        }
        if (flags.isEmpty()) {
            flags.add(r.proxyType().isBlank() ? "Residential/Standard" : r.proxyType());
        }
        if (r.riskScore() >= 0) {
            flags.add("Risk " + r.riskScore() + "/100");
            if (r.riskScore() >= 50 && tagColor == ChatFormatting.GREEN) tagColor = ChatFormatting.GOLD;
        }

        StringBuilder loc = new StringBuilder();
        if (!r.city().isBlank()) loc.append(r.city());
        if (!r.region().isBlank()) {
            if (!loc.isEmpty()) loc.append(", ");
            loc.append(r.region());
        }
        if (!r.country().isBlank()) {
            if (!loc.isEmpty()) loc.append(", ");
            loc.append(r.country());
        }
        if (!r.countryCode().isBlank()) loc.append(" (").append(r.countryCode()).append(")");

        String ispLine = r.isp().isBlank() ? "Unknown" : r.isp();
        boolean showOrg = !r.org().isBlank() && !r.org().equalsIgnoreCase(r.isp());
        String r24 = AdminPresets.toRange24(r.ip());

        MutableComponent msg = Component.literal("[IP Lookup] ").withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.BOLD)
                .append(Component.literal(r.ip()).withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD))
                .append(Component.literal("  ["))
                .append(Component.literal(String.join(" · ", flags)).withStyle(tagColor, ChatFormatting.BOLD))
                .append(Component.literal("]"))
                .append(Component.literal("\n  Loc: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(loc.isEmpty() ? "Unknown" : loc.toString()).withStyle(ChatFormatting.AQUA))
                .append(Component.literal("  |  ISP: ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(ispLine).withStyle(ChatFormatting.YELLOW));

        if (showOrg) {
            msg.append(Component.literal("\n  Org: ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(r.org()).withStyle(ChatFormatting.WHITE));
        }
        if (!r.asn().isBlank()) {
            msg.append(Component.literal(showOrg ? "  |  ASN: " : "\n  ASN: ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(r.asn()).withStyle(ChatFormatting.LIGHT_PURPLE));
        }

        msg.append(Component.literal("\n  "))
                .append(urlBtn("[IPLocation]", "https://www.iplocation.net/ip-lookup?query=" + r.ip(), ChatFormatting.AQUA))
                .append(Component.literal(" "))
                .append(urlBtn("[IPInfo]", "https://ipinfo.io/" + r.ip(), ChatFormatting.AQUA))
                .append(Component.literal(" "))
                .append(urlBtn("[Scamalytics]", "https://scamalytics.com/ip/" + r.ip(), ChatFormatting.GOLD))
                .append(Component.literal(" "))
                .append(urlBtn("[AbuseIPDB]", "https://www.abuseipdb.com/check/" + r.ip(), ChatFormatting.RED))
                .append(Component.literal(" "))
                .append(Component.literal("[Copy IP]").withStyle(Style.EMPTY
                        .withColor(ChatFormatting.GREEN)
                        .withClickEvent(new ClickEvent.CopyToClipboard(r.ip()))
                        .withHoverEvent(new HoverEvent.ShowText(Component.literal("Copy " + r.ip())))))
                .append(Component.literal(" "))
                .append(Component.literal("[Fill /banip /24]").withStyle(Style.EMPTY
                        .withColor(ChatFormatting.RED)
                        .withClickEvent(new ClickEvent.SuggestCommand("/banip " + r24 + " "))
                        .withHoverEvent(new HoverEvent.ShowText(
                                Component.literal("Prefill chat (never autosends): /banip " + r24 + " ")))));

        sendClientMsg(msg);
    }

    private static MutableComponent urlBtn(String label, String url, ChatFormatting color) {
        return Component.literal(label).withStyle(Style.EMPTY
                .withColor(color)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent.OpenUrl(URI.create(url)))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Open in browser: " + url).withStyle(color))));
    }

    private static void sendClientMsg(Component msg) {
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) {
                mc.player.sendSystemMessage(msg);
            }
        });
    }

    private static String normalizeIp(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.startsWith("/")) s = s.substring(1);
        if (s.contains("*")) s = s.replace("*", "1");
        if (!IntelStore.isValidIpOrWildcard(s)) return null;
        return s;
    }

    private static boolean isOnline(Minecraft mc, String name) {
        if (mc.getConnection() == null) return false;
        for (PlayerInfo pi : mc.getConnection().getOnlinePlayers()) {
            if (pi.getProfile().name().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    private static String str(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return (el != null && el.isJsonPrimitive()) ? el.getAsString() : "";
    }

    private static boolean bool(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        return el != null && el.isJsonPrimitive() && el.getAsBoolean();
    }
}
