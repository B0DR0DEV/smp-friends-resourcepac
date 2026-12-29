package ru.rulexworld.hud;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import java.util.Locale;

public final class RulexQuestHud implements ClientModInitializer {
    private static volatile Quest quest = null;
    private static volatile boolean finished = false;

    public record HandshakePayload(String value) implements CustomPayload {
        public static final Id<HandshakePayload> ID = new Id<>(Identifier.of("rulesmp", "handshake"));
        public static final PacketCodec<RegistryByteBuf, HandshakePayload> CODEC = PacketCodec.tuple(PacketCodecs.STRING, HandshakePayload::value, HandshakePayload::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
    public record QuestPayload(String data) implements CustomPayload {
        public static final Id<QuestPayload> ID = new Id<>(Identifier.of("rulesmp", "quest"));
        public static final PacketCodec<RegistryByteBuf, QuestPayload> CODEC = PacketCodec.tuple(PacketCodecs.STRING, QuestPayload::data, QuestPayload::new);
        @Override public Id<? extends CustomPayload> getId() { return ID; }
    }
    private record Quest(String name, String material, int have, int need, long reward) {}

    @Override public void onInitializeClient() {
        PayloadTypeRegistry.playC2S().register(HandshakePayload.ID, HandshakePayload.CODEC);
        PayloadTypeRegistry.playS2C().register(QuestPayload.ID, QuestPayload.CODEC);
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> ClientPlayNetworking.send(new HandshakePayload("ready")));
        ClientPlayNetworking.registerGlobalReceiver(QuestPayload.ID, (payload, context) -> {
            String raw = payload.data();
            context.client().execute(() -> {
                if ("DONE".equals(raw)) { finished = true; quest = null; return; }
                String[] p = raw.split("\\t", -1);
                if (p.length != 6) return;
                try { quest = new Quest(p[1], p[2], Integer.parseInt(p[3]), Integer.parseInt(p[4]), Long.parseLong(p[5])); finished = false; }
                catch (NumberFormatException ignored) { }
            });
        });
        HudRenderCallback.EVENT.register((draw, tickCounter) -> render(draw));
    }

    private static void render(net.minecraft.client.gui.DrawContext draw) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || client.options.hudHidden) return;
        int x = 10, y = 10, width = 186, height = 58;
        draw.fill(x, y, x + width, y + height, 0xD90A1220);
        draw.fill(x, y, x + 2, y + height, 0xFF42D9E8);
        draw.fill(x + 2, y, x + width, y + 1, 0xAA42D9E8);
        draw.drawTextWithShadow(client.textRenderer, "RULEX SMP  /  QUEST", x + 8, y + 6, 0xFF78E8F0);
        if (finished) {
            draw.drawTextWithShadow(client.textRenderer, "Все задания выполнены!", x + 8, y + 27, 0xFF8CFFB0);
            return;
        }
        Quest q = quest;
        if (q == null) {
            draw.drawTextWithShadow(client.textRenderer, "Синхронизация заданий...", x + 8, y + 27, 0xFFB7C7D9);
            return;
        }
        ItemStack icon = itemFor(q.material());
        draw.drawItem(icon, x + 8, y + 25);
        draw.drawTextWithShadow(client.textRenderer, trim(q.name(), 19), x + 31, y + 24, 0xFFFFFFFF);
        draw.drawTextWithShadow(client.textRenderer, q.have() + " / " + q.need() + "   +" + q.reward(), x + 31, y + 38, 0xFF9FB5C9);
        int barX = x + 8, barY = y + 53, barW = width - 16;
        draw.fill(barX, barY, barX + barW, barY + 2, 0xFF26364A);
        int fill = q.need() <= 0 ? 0 : MathHelper.clamp((int)(barW * (double)q.have() / q.need()), 0, barW);
        draw.fill(barX, barY, barX + fill, barY + 2, 0xFF42D9E8);
    }
    private static ItemStack itemFor(String material) {
        String id = material == null ? "paper" : material.toLowerCase(Locale.ROOT);
        var item = Registries.ITEM.get(Identifier.of("minecraft", id));
        return item == Items.AIR ? Items.PAPER.getDefaultStack() : item.getDefaultStack();
    }
    private static String trim(String s, int max) { return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…"; }
}
