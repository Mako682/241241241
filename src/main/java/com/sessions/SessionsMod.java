package com.sessions;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SessionsMod implements ClientModInitializer {
    public static final String MOD_ID = "paysessions";
    private static final Identifier PAYMENT_HUD_ID =
            Identifier.fromNamespaceAndPath(MOD_ID, "hud_overlay");

    // Matches messages like: "PlayerName paid you $500", "PlayerName paid you $2.5K", or "PlayerName paid you 500"
    private static final Pattern PAYMENT_PATTERN =
            Pattern.compile("([A-Za-z0-9_]{3,16}) paid you \\$?([0-9,.]+[kKmMbB]?)", Pattern.CASE_INSENSITIVE);

    public record Entry(String payerName, String amountText, double numericAmount, long expiresAtMs) {}

    public static class Config {
        public long displayDurationMs = 5000L;
        public boolean hudEnabled = true;
    }

    public static class Pending {
        public final Deque<Entry> queue = new ArrayDeque<>();
    }

    public static class Session {
        public Entry active;
        public double profitPerDay = 0.0;
        public int paymentsToday = 0;
        public LocalDate trackedDay = LocalDate.now();

        public void rollDayIfNeeded() {
            LocalDate today = LocalDate.now();
            if (!today.equals(trackedDay)) {
                trackedDay = today;
                profitPerDay = 0.0;
                paymentsToday = 0;
            }
        }
    }

    private final Config config = new Config();
    private final Pending pending = new Pending();
    private final Session session = new Session();

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(ClientCommandManager.literal("ses")
                .executes(ctx -> {
                    config.hudEnabled = !config.hudEnabled;
                    ctx.getSource().sendFeedback(Component.literal(
                        "§a[SessionsMod] §fHUD " + (config.hudEnabled ? "§aON" : "§cOFF")
                    ));
                    return 1;
                })
                .then(ClientCommandManager.literal("toggle").executes(ctx -> {
                    config.hudEnabled = !config.hudEnabled;
                    ctx.getSource().sendFeedback(Component.literal(
                        "§a[SessionsMod] §fHUD " + (config.hudEnabled ? "§aON" : "§cOFF")
                    ));
                    return 1;
                }))
                .then(ClientCommandManager.literal("reset").executes(ctx -> {
                    session.profitPerDay = 0.0;
                    session.paymentsToday = 0;
                    ctx.getSource().sendFeedback(Component.literal(
                        "§a[SessionsMod] §fProfit per day reset to $0."
                    ));
                    return 1;
                }))
                .then(ClientCommandManager.literal("test").executes(ctx -> {
                    Minecraft mc = Minecraft.getInstance();
                    String name = (mc.player != null) ? mc.player.getGameProfile().getName() : mc.getUser().getName();
                    recordPayment(name, "$500");
                    ctx.getSource().sendFeedback(Component.literal(
                        "§a[SessionsMod] §fTest payment from " + name + " queued."
                    ));
                    return 1;
                }))
            );
        });

        ClientReceiveMessageEvents.GAME.register((Component message, boolean overlay) -> {
            String plain = message.getString().replaceAll("§[0-9a-fk-orA-FK-OR]", "");
            Matcher matcher = PAYMENT_PATTERN.matcher(plain);
            if (matcher.find()) {
                recordPayment(matcher.group(1), matcher.group(2));
            }
        });

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.HOTBAR,
                PAYMENT_HUD_ID,
                (GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) -> {
                    Minecraft mc = Minecraft.getInstance();
                    if (mc.player == null || mc.options.hideGui || !config.hudEnabled) {
                        return;
                    }

                    session.rollDayIfNeeded();
                    renderProfitPerDay(graphics, mc);

                    long now = System.currentTimeMillis();
                    if (session.active == null || now > session.active.expiresAtMs()) {
                        session.active = pending.queue.pollFirst();
                    }
                    if (session.active != null) {
                        renderPaymentCard(graphics, mc, session.active);
                    }
                }
        );
    }

    private void recordPayment(String payer, String rawAmount) {
        session.rollDayIfNeeded();
        double parsed = parseAmount(rawAmount);
        session.profitPerDay += parsed;
        session.paymentsToday++;
        long now = System.currentTimeMillis();
        pending.queue.addLast(new Entry(payer, rawAmount, parsed, now + config.displayDurationMs));
    }

    private double parseAmount(String raw) {
        try {
            String cleaned = raw.replace("$", "").replace(",", "").trim().toUpperCase();
            double mult = 1.0;
            if (cleaned.endsWith("K")) {
                mult = 1_000.0;
                cleaned = cleaned.substring(0, cleaned.length() - 1);
            } else if (cleaned.endsWith("M")) {
                mult = 1_000_000.0;
                cleaned = cleaned.substring(0, cleaned.length() - 1);
            } else if (cleaned.endsWith("B")) {
                mult = 1_000_000_000.0;
                cleaned = cleaned.substring(0, cleaned.length() - 1);
            }
            return Double.parseDouble(cleaned) * mult;
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }

    private String formatCurrency(double value) {
        if (value >= 1_000_000_000) return String.format("$%.2fB", value / 1_000_000_000.0);
        if (value >= 1_000_000) return String.format("$%.2fM", value / 1_000_000.0);
        if (value >= 1_000) return String.format("$%.2fK", value / 1_000.0);
        return String.format("$%,.0f", value);
    }

    private void renderProfitPerDay(GuiGraphicsExtractor graphics, Minecraft mc) {
        int x = 8;
        int y = 8;
        graphics.fill(x, y, x + 140, y + 34, 0xAA101010);
        graphics.text(mc.font, Component.literal("§eProfit / Day"), x + 6, y + 5, 0xFFFFFF55, true);
        graphics.text(
                mc.font,
                Component.literal("§a" + formatCurrency(session.profitPerDay) + " §7(" + session.paymentsToday + ")"),
                x + 6,
                y + 19,
                0xFF55FF55,
                true
        );
    }

    private void renderPaymentCard(GuiGraphicsExtractor graphics, Minecraft mc, Entry entry) {
        int x = (graphics.guiWidth() - 180) / 2;
        int y = 24;

        graphics.fill(x, y, x + 180, y + 40, 0xCC141414);
        PlayerSkin skin = resolvePlayerSkin(mc, entry.payerName());
        PlayerFaceExtractor.extractRenderState(graphics, skin, x + 6, y + 4, 32);

        graphics.text(mc.font, Component.literal(entry.payerName() + " paid you!"), x + 44, y + 8, 0xFF55FF55, true);
        graphics.text(mc.font, Component.literal("Amount: " + entry.amountText()), x + 44, y + 22, 0xFFFFFFFF, true);
    }

    private PlayerSkin resolvePlayerSkin(Minecraft mc, String username) {
        if (mc.getConnection() != null) {
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                GameProfile profile = info.getProfile();
                if (profile != null && profile.name().equalsIgnoreCase(username)) {
                    return info.getSkin();
                }
            }
        }
        return DefaultPlayerSkin.getDefaultSkin();
    }
}
