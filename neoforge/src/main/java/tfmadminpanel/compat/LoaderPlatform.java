package tfmadminpanel.compat;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Loader-specific hooks (NeoForge 26.3 / 26.4 implementation).
 */
public final class LoaderPlatform {
    @FunctionalInterface
    public interface ScreenInitCallback {
        void onInit(Minecraft mc, Screen screen, int width, int height, Consumer<AbstractWidget> addWidget);
    }

    @FunctionalInterface
    public interface ScrollHandler {
        boolean onScroll(Screen screen, double mx, double my, double dx, double dy);
    }

    @FunctionalInterface
    public interface ClickHandler {
        boolean onClick(Screen screen, net.minecraft.client.input.MouseButtonEvent event);
    }

    private static final List<KeyMapping> KEYS = new ArrayList<>();
    private static final Map<Screen, List<ScrollHandler>> SCROLLERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Screen, List<ClickHandler>> CLICKERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Screen, List<ClickHandler>> RELEASERS = Collections.synchronizedMap(new WeakHashMap<>());
    private static boolean scrollWired = false;
    private static boolean clickWired = false;
    private static boolean releaseWired = false;

    private LoaderPlatform() {}

    public static void init(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> {
            for (KeyMapping k : KEYS) e.register(k);
        });
    }

    public static Path configDir() {
        return FMLPaths.CONFIGDIR.get();
    }

    public static boolean isModLoaded(String modId) {
        return ModList.get() != null && ModList.get().isLoaded(modId);
    }

    public static KeyMapping registerKey(KeyMapping key) {
        KEYS.add(key);
        return key;
    }

    public static void onClientTick(Consumer<Minecraft> cb) {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> cb.accept(Minecraft.getInstance()));
    }

    public static void onGameMessage(BiConsumer<Component, Boolean> cb) {
        NeoForge.EVENT_BUS.addListener((ClientChatReceivedEvent.System e) -> cb.accept(e.getMessage(), e.isOverlay()));
    }

    public static void onAllowGameMessage(java.util.function.BiPredicate<Component, Boolean> allow) {
        NeoForge.EVENT_BUS.addListener((ClientChatReceivedEvent.System e) -> {
            if (!allow.test(e.getMessage(), e.isOverlay())) {
                e.setCanceled(true);
            }
        });
    }

    public static void onChatMessage(Consumer<Component> cb) {
        NeoForge.EVENT_BUS.addListener((ClientChatReceivedEvent.Player e) -> cb.accept(e.getMessage()));
    }

    public static void onModifyGameMessage(BiFunction<Component, Boolean, Component> cb) {
        NeoForge.EVENT_BUS.addListener((ClientChatReceivedEvent.System e) -> {
            Component next = cb.apply(e.getMessage(), e.isOverlay());
            if (next != null && next != e.getMessage()) {
                e.setMessage(next);
            }
        });
    }

    public static void onHudRender(Consumer<GuiGraphicsExtractor> cb) {
        HudCompat.register(cb);
    }

    public static void onScreenInit(ScreenInitCallback cb) {
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Init.Post e) ->
                cb.onInit(Minecraft.getInstance(), e.getScreen(), e.getScreen().width, e.getScreen().height, e::addListener));
    }

    public static void onScreenScroll(Screen screen, ScrollHandler handler) {
        if (!scrollWired) {
            scrollWired = true;
            NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseScrolled.Pre e) -> {
                List<ScrollHandler> list = SCROLLERS.get(e.getScreen());
                if (list != null) {
                    for (ScrollHandler h : list) {
                        if (h.onScroll(e.getScreen(), e.getMouseX(), e.getMouseY(), e.getScrollDeltaX(), e.getScrollDeltaY())) {
                            e.setCanceled(true);
                            return;
                        }
                    }
                }
            });
        }
        SCROLLERS.computeIfAbsent(screen, s -> new ArrayList<>()).add(handler);
    }

    public static void onScreenClick(Screen screen, ClickHandler handler) {
        if (!clickWired) {
            clickWired = true;
            NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseButtonPressed.Pre e) -> {
                List<ClickHandler> list = CLICKERS.get(e.getScreen());
                if (list != null) {
                    for (ClickHandler h : list) {
                        if (h.onClick(e.getScreen(), e.getMouseButtonEvent())) {
                            e.setCanceled(true);
                            return;
                        }
                    }
                }
            });
        }
        CLICKERS.computeIfAbsent(screen, s -> new ArrayList<>()).add(handler);
    }

    public static void onScreenRelease(Screen screen, ClickHandler handler) {
        if (!releaseWired) {
            releaseWired = true;
            NeoForge.EVENT_BUS.addListener((ScreenEvent.MouseButtonReleased.Pre e) -> {
                List<ClickHandler> list = RELEASERS.get(e.getScreen());
                if (list != null) {
                    for (ClickHandler h : list) {
                        if (h.onClick(e.getScreen(), e.getMouseButtonEvent())) {
                            e.setCanceled(true);
                            return;
                        }
                    }
                }
            });
        }
        RELEASERS.computeIfAbsent(screen, s -> new ArrayList<>()).add(handler);
    }

    public static void registerClearReportsCommand(Supplier<Component> toggle) {
        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent e) ->
                e.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("clearreports")
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(toggle, false);
                            return 1;
                        })));
    }

    public static void registerEaglerBotCommand(Supplier<Component> toggleAutoBan, Supplier<Component> toggleDetector) {
        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent e) ->
                e.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("eaglerbot")
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("autoban")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(toggleAutoBan, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("toggle")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(toggleDetector, false);
                                    return 1;
                                }))
                )
        );
    }

    public static void registerBuildDetectCommand(
            Supplier<Component> toggle,
            Supplier<Component> scan,
            Supplier<Component> clear,
            Function<String, Component> dismiss) {
        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent e) ->
                e.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("builddetect")
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("toggle")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(toggle, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("scan")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(scan, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("clear")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(clear, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("dismiss")
                                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("key", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String key = StringArgumentType.getString(ctx, "key");
                                            ctx.getSource().sendSuccess(() -> dismiss.apply(key), false);
                                            return 1;
                                        })))
                )
        );
    }

    public static void registerBanHammerCommand(
            Supplier<Component> status,
            Supplier<Component> toggle,
            Function<String, Component> whack,
            Function<String, Component> setCmd,
            Function<String, Component> bind,
            Supplier<Component> unbind,
            Supplier<Component> allow) {
        NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent e) ->
                e.getDispatcher().register(LiteralArgumentBuilder.<CommandSourceStack>literal("banhammer")
                        .executes(ctx -> {
                            ctx.getSource().sendSuccess(status, false);
                            return 1;
                        })
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("status")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(status, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("toggle")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(toggle, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("whack")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(() -> whack.apply(""), false);
                                    return 1;
                                })
                                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("mode", StringArgumentType.word())
                                        .executes(ctx -> {
                                            String mode = StringArgumentType.getString(ctx, "mode");
                                            ctx.getSource().sendSuccess(() -> whack.apply(mode), false);
                                            return 1;
                                        })))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("cmd")
                                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("command", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String command = StringArgumentType.getString(ctx, "command");
                                            ctx.getSource().sendSuccess(() -> setCmd.apply(command), false);
                                            return 1;
                                        })))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("bind")
                                .then(RequiredArgumentBuilder.<CommandSourceStack, String>argument("command", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            String command = StringArgumentType.getString(ctx, "command");
                                            ctx.getSource().sendSuccess(() -> bind.apply(command), false);
                                            return 1;
                                        })))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("allow")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(allow, false);
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<CommandSourceStack>literal("unbind")
                                .executes(ctx -> {
                                    ctx.getSource().sendSuccess(unbind, false);
                                    return 1;
                                }))
                )
        );
    }
}
