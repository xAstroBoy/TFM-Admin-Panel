package tfmadminpanel.compat;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.nio.file.Path;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Loader-specific hooks (Fabric implementation).
 * NeoForge and Forge subprojects replace this class with their native equivalents.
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

    private LoaderPlatform() {}

    public static Path configDir() {
        return FabricLoader.getInstance().getConfigDir();
    }

    public static boolean isModLoaded(String modId) {
        return FabricLoader.getInstance().isModLoaded(modId);
    }

    public static KeyMapping registerKey(KeyMapping key) {
        return KeyMappingHelper.registerKeyMapping(key);
    }

    public static void onClientTick(Consumer<Minecraft> cb) {
        ClientTickEvents.END_CLIENT_TICK.register(cb::accept);
    }

    public static void onGameMessage(BiConsumer<Component, Boolean> cb) {
        ClientReceiveMessageEvents.GAME.register(cb::accept);
    }

    public static void onAllowGameMessage(java.util.function.BiPredicate<Component, Boolean> allow) {
        ClientReceiveMessageEvents.ALLOW_GAME.register(allow::test);
    }

    public static void onChatMessage(Consumer<Component> cb) {
        ClientReceiveMessageEvents.ALLOW_CHAT.register((message, signed, sender, params, time) -> {
            if (message != null) cb.accept(message);
            return true;
        });
    }

    public static void onModifyGameMessage(BiFunction<Component, Boolean, Component> cb) {
        ClientReceiveMessageEvents.MODIFY_GAME.register(cb::apply);
    }

    public static void onHudRender(Consumer<GuiGraphicsExtractor> cb) {
        HudCompat.register(cb);
    }

    public static void onScreenInit(ScreenInitCallback cb) {
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) ->
                cb.onInit(mc, screen, w, h, widget -> Screens.getWidgets(screen).add(widget)));
    }

    public static void onScreenScroll(Screen screen, ScrollHandler handler) {
        ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, dx, dy) -> !handler.onScroll(s, mx, my, dx, dy));
    }

    public static void onScreenClick(Screen screen, ClickHandler handler) {
        ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !handler.onClick(s, event));
    }

    public static void onScreenRelease(Screen screen, ClickHandler handler) {
        ScreenMouseEvents.allowMouseRelease(screen).register((s, event) -> !handler.onClick(s, event));
    }

    public static void registerClearReportsCommand(Supplier<Component> toggle) {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("clearreports")
                        .executes(ctx -> {
                            ctx.getSource().sendFeedback(toggle.get());
                            return 1;
                        })));
    }

    public static void registerEaglerBotCommand(Supplier<Component> toggleAutoBan, Supplier<Component> toggleDetector) {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("eaglerbot")
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("autoban")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(toggleAutoBan.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("toggle")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(toggleDetector.get());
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
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("builddetect")
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("toggle")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(toggle.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("scan")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(scan.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("clear")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(clear.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("dismiss")
                                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("key", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            ctx.getSource().sendFeedback(dismiss.apply(StringArgumentType.getString(ctx, "key")));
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
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(LiteralArgumentBuilder.<FabricClientCommandSource>literal("banhammer")
                        .executes(ctx -> {
                            ctx.getSource().sendFeedback(status.get());
                            return 1;
                        })
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("status")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(status.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("toggle")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(toggle.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("whack")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(whack.apply(""));
                                    return 1;
                                })
                                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("mode", StringArgumentType.word())
                                        .executes(ctx -> {
                                            ctx.getSource().sendFeedback(whack.apply(StringArgumentType.getString(ctx, "mode")));
                                            return 1;
                                        })))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("cmd")
                                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("command", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            ctx.getSource().sendFeedback(setCmd.apply(StringArgumentType.getString(ctx, "command")));
                                            return 1;
                                        })))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("bind")
                                .then(RequiredArgumentBuilder.<FabricClientCommandSource, String>argument("command", StringArgumentType.greedyString())
                                        .executes(ctx -> {
                                            ctx.getSource().sendFeedback(bind.apply(StringArgumentType.getString(ctx, "command")));
                                            return 1;
                                        })))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("allow")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(allow.get());
                                    return 1;
                                }))
                        .then(LiteralArgumentBuilder.<FabricClientCommandSource>literal("unbind")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(unbind.get());
                                    return 1;
                                }))
                )
        );
    }
}
