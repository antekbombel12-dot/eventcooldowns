package pl.cooldown;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;

import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.Map;

public class EventCooldowns implements ClientModInitializer {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Map<String, Integer> CONFIG = new LinkedHashMap<>();
    private static final Map<String, Entry> ACTIVE = new LinkedHashMap<>();

    private static class Entry {
        final ItemStack icon;
        final long endMs;
        Entry(ItemStack icon, long endMs) { this.icon = icon; this.endMs = endMs; }
    }

    @Override
    public void onInitializeClient() {
        loadConfig();

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (world.isClient) trigger(player.getStackInHand(hand));
            return ActionResult.PASS;
        });

        UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (world.isClient) trigger(player.getStackInHand(hand));
            return ActionResult.PASS;
        });

        HudRenderCallback.EVENT.register(EventCooldowns::render);

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommandManager.literal("cdadd")
                .then(ClientCommandManager.argument("sekundy", IntegerArgumentType.integer(1, 86400))
                    .executes(ctx -> {
                        MinecraftClient mc = MinecraftClient.getInstance();
                        if (mc.player == null) return 0;
                        ItemStack held = mc.player.getMainHandStack();
                        if (held.isEmpty()) {
                            ctx.getSource().sendFeedback(Text.literal("Trzymaj item w rece!"));
                            return 0;
                        }
                        String n = norm(held.getName().getString());
                        int sec = IntegerArgumentType.getInteger(ctx, "sekundy");
                        CONFIG.put(n, sec);
                        saveConfig();
                        ctx.getSource().sendFeedback(Text.literal("Dodano: " + n + " = " + sec + "s"));
                        return 1;
                    }))));

        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
            dispatcher.register(ClientCommandManager.literal("cdname").executes(ctx -> {
                MinecraftClient mc = MinecraftClient.getInstance();
                if (mc.player == null) return 0;
                String n = norm(mc.player.getMainHandStack().getName().getString());
                ctx.getSource().sendFeedback(Text.literal("Nazwa itemu: " + n));
                return 1;
            })));
    }

    private static void trigger(ItemStack stack) {
        if (stack.isEmpty()) return;
        String name = norm(stack.getName().getString());
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Integer> e : CONFIG.entrySet()) {
            if (!name.contains(e.getKey())) continue;
            Entry cur = ACTIVE.get(e.getKey());
            if (cur != null && cur.endMs > now) return;
            ACTIVE.put(e.getKey(), new Entry(stack.copyWithCount(1), now + e.getValue() * 1000L));
            return;
        }
    }

    private static void render(DrawContext ctx, Object tickCounter) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.player == null || mc.options.hudHidden || ACTIVE.isEmpty()) return;

        long now = System.currentTimeMillis();
        ACTIVE.values().removeIf(en -> now - en.endMs > 3000);

        int baseY = mc.getWindow().getScaledHeight() - 4;
        int i = 0;
        for (Entry en : ACTIVE.values()) {
            int y = baseY - 20 * (i + 1) + 2;
            long left = en.endMs - now;
            String text;
            int color;
            if (left > 0) {
                long s = (left + 999) / 1000;
                text = (s / 60) + ":" + String.format("%02d", s % 60);
                color = 0xFFFFFFFF;
            } else {
                text = "GOTOWE";
                color = 0xFF55FF55;
            }
            ctx.drawItem(en.icon, 4, y);
            ctx.drawText(mc.textRenderer, text, 24, y + 4, color, true);
            i++;
        }
    }

    private static String norm(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.replace('ł', 'l').replace('Ł', 'L').toLowerCase().trim();
    }

    private static void saveConfig() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("eventcooldowns.json");
        try (Writer w = Files.newBufferedWriter(file)) {
            GSON.toJson(CONFIG, w);
        } catch (Exception ex) {
            ex.printStackTrace();
        }
    }

    private static void loadConfig() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("eventcooldowns.json");
        Map<String, Integer> data = null;
        try {
            if (Files.exists(file)) {
                try (Reader r = Files.newBufferedReader(file)) {
                    data = GSON.fromJson(r, new TypeToken<LinkedHashMap<String, Integer>>() {}.getType());
                }
            }
            if (data == null) {
                data = new LinkedHashMap<>();
                data.put("hydroklatka", 180);
                data.put("block widma", 180);
                data.put("boski topor", 60);
                data.put("nirlotka", 180);
                try (Writer w = Files.newBufferedWriter(file)) {
                    GSON.toJson(data, w);
                }
            }
        } catch (Exception ex) {
            ex.printStackTrace();
            return;
        }
        for (Map.Entry<String, Integer> e : data.entrySet()) {
            CONFIG.put(norm(e.getKey()), e.getValue());
        }
    }
}
