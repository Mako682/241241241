package com.sessions;

import com.mojang.authlib.GameProfile;
import net.fabricmc.api.ClientModInitializer;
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

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SessionsMod implements ClientModInitializer {
    public static final String MOD_ID = "paysessions";
    private static final Identifier PAYMENT_HUD_ID =
            Identifier.fromNamespaceAndPath(MOD_ID, "payment_notification");

    // Matches messages like: "PlayerName paid you $500" or "PlayerName paid you 500"
    private static final Pattern PAYMENT_PATTERN =
            Pattern.compile("([A-Za-z0-9_]{3,16}) paid you \\$?([0-9,.]+)", Pattern.CASE_INSENSITIVE);

    public record Entry(String payerName, String amount, long expiresAtMs) {}

    public static class Config {
        public long displayDurationMs = 5000L;
    }

    public static class Pending {
        public final Deque<Entry> queue = new ArrayDeque<>();
    }

    public static class Session {
        public Entry active;
    }

    private final Config config = new Config();
    private final Pending pending = new Pending();
    private final Session session = new Session();

    @Override
    public void onInitializeClient() {
        ClientReceiveMessageEvents.GAME.register((Component message, boolean overlay) -> {
            String plain = message.getString();
            Matcher matcher = PAYMENT_PATTERN.matcher(plain);
            if (matcher.find()) {
                String payer = matcher.group(1);
                String amount = matcher.group(2);
                long now = System.currentTimeMillis();
                pending.queue.addLast(new Entry(payer, amount, now + config.displayDurationMs));
            }
        });

        HudElementRegistry.attachElementAfter(
                VanillaHudElements.HOTBAR,
                PAYMENT_HUD_ID,
                (GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) -> {
                    long now = System.currentTimeMillis();
                    if (session.active == null || now > session.active.expiresAtMs()) {
                        session.active = pending.queue.pollFirst();
                    }
                    if (session.active == null) {
                        return;
                    }
                    renderPaymentCard(graphics, session.active);
                }
        );
    }

    private void renderPaymentCard(GuiGraphicsExtractor graphics, Entry entry) {
        Minecraft mc = Minecraft.getInstance();
        int screenWidth = graphics.guiWidth();
        int x = (screenWidth - 180) / 2;
        int y = 24;

        // Background card (ARGB color)
        graphics.fill(x, y, x + 180, y + 40, 0xCC141414);

        // Player skin head rendered via PlayerFaceExtractor
        PlayerSkin skin = resolvePlayerSkin(mc, entry.payerName());
        PlayerFaceExtractor.extractRenderState(graphics, skin, x + 6, y + 4, 32);

        graphics.text(mc.font, Component.literal(entry.payerName() + " paid you!"), x + 44, y + 8, 0xFF55FF55, true);
        graphics.text(mc.font, Component.literal("Amount: " + entry.amount()), x + 44, y + 22, 0xFFFFFFFF, true);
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
        return DefaultPlayerSkin.get(new GameProfile(UUID.randomUUID(), username));
    }
}
