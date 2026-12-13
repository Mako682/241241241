package com.sessions;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SessionsMod implements ClientModInitializer {
    public static final String MOD_ID = "paysessions";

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

        HudRenderCallback.EVENT.register((GuiGraphics graphics, float tickDelta) -> {
            long now = System.currentTimeMillis();
            if (session.active == null || now > session.active.expiresAtMs()) {
                session.active = pending.queue.pollFirst();
            }
            if (session.active == null) {
                return;
            }
            renderPaymentCard(graphics, session.active);
        });
    }

    private void renderPaymentCard(GuiGraphics graphics, Entry entry) {
        Minecraft mc = Minecraft.getInstance();
        int screenWidth = mc.getWindow().getGuiScaledWidth();
        int x = (screenWidth - 180) / 2;
        int y = 24;

        // Background card
        graphics.fill(x, y, x + 180, y + 40, 0xCC141414);

        // Player skin head (8x8 face at u=8,v=8 and hat layer at u=40,v=8)
        ResourceLocation skin = resolvePlayerSkin(mc, entry.payerName());
        if (skin != null) {
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            RenderSystem.setShaderTexture(0, skin);
            graphics.blit(skin, x + 6, y + 4, 32, 32, 8, 8, 8, 8, 64, 64);
            graphics.blit(skin, x + 6, y + 4, 32, 32, 40, 8, 8, 8, 64, 64);
        }

        graphics.drawString(mc.font, entry.payerName() + " paid you!", x + 44, y + 8, 0x55FF55, true);
        graphics.drawString(mc.font, "Amount: " + entry.amount(), x + 44, y + 22, 0xFFFFFF, true);
    }

    private ResourceLocation resolvePlayerSkin(Minecraft mc, String username) {
        if (mc.getConnection() != null) {
            for (PlayerInfo info : mc.getConnection().getOnlinePlayers()) {
                if (info.getProfile().getName().equalsIgnoreCase(username)) {
                    return info.getSkin().texture();
                }
            }
        }
        return ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    }
}
```[cite: 10]

Paste this into GitHub with the exact file path `src/main/java/com/sessions/SessionsMod.java`[cite: 10].
