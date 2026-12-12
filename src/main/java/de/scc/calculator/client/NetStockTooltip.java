package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.client.screen.SccGui;
import de.scc.calculator.network.FluidBuckets;
import de.scc.calculator.network.SubstanceItem;
import de.scc.calculator.network.WirelessAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Original client {@code NetStockTooltip}: shows network stock and reservations
 * on hovered items when the player carries a linked wireless terminal. The
 * server answer is cached by {@link PlatformNetworkClient#stockCount}.
 */
public final class NetStockTooltip {
    private static final long FRESH_MS = 4000L;
    private static final long RETRY_MS = 1500L;
    private static final Map<String, Long> ASKED = new HashMap<>();
    private static final Set<String> QUEUE = new LinkedHashSet<>();
    private static int ticks;

    private NetStockTooltip() { }

    /** Appends the network lines to one hovered item tooltip. */
    public static void onTooltip(ItemStack stack, List<Component> tooltip) {
        if (stack.isEmpty() || !SccConfig.get().stockTooltip) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || WirelessAccess.findAny(player).isEmpty()) return;
        boolean[] fluid = new boolean[1];
        String key = keyOf(stack, fluid);
        if (key == null) return;
        long now = System.currentTimeMillis();
        long count = PlatformNetworkClient.stockCount(key);
        Long asked = ASKED.get(key);
        boolean stale = asked == null || now - asked > (count < 0L ? RETRY_MS : FRESH_MS);
        if (stale) QUEUE.add(key);
        if (count >= 0L) {
            String amount = fluid[0] ? fluidAmount(count) : SccGui.num(count);
            tooltip.add(Component.translatable("scc.tooltip.innetwork", amount)
                    .withStyle(count > 0L ? ChatFormatting.DARK_AQUA : ChatFormatting.DARK_GRAY));
            long reserved = PlatformNetworkClient.stockReserved(key);
            if (reserved > 0L && count > 0L) {
                tooltip.add(Component.translatable("scc.tooltip.innetwork.reserved", SccGui.num(reserved))
                        .withStyle(ChatFormatting.GOLD));
            }
        }
    }

    /** Original 5-tick batch: at most 24 hovered keys per request. */
    public static void tick() {
        if (++ticks % 5 != 0 || QUEUE.isEmpty()) return;
        if (Minecraft.getInstance().getConnection() == null) {
            QUEUE.clear();
            return;
        }
        List<String> batch = new ArrayList<>(24);
        long now = System.currentTimeMillis();
        Iterator<String> iterator = QUEUE.iterator();
        while (iterator.hasNext() && batch.size() < 24) {
            String key = iterator.next();
            iterator.remove();
            batch.add(key);
            ASKED.put(key, now);
        }
        PlatformNetworkClient.sendToServer(new WirelessAccess.StockQueryPayload(batch, List.of()));
    }

    static String fluidAmount(long amount) {
        if (amount < 1000L) return amount + " mB";
        long tenths = amount / 100L;
        return tenths % 10L != 0L && amount < 100_000L
                ? SccGui.num(tenths / 10L) + "." + tenths % 10L + " B"
                : SccGui.num(amount / 1000L) + " B";
    }

    @Nullable
    static String keyOf(ItemStack stack, boolean[] fluidFlag) {
        try {
            Fluid fluid = FluidBuckets.fluidOf(stack);
            if (fluid != null && fluid != Fluids.EMPTY) {
                ResourceLocation id = BuiltInRegistries.FLUID.getKey(fluid);
                StackKey key = SubstanceItem.fluidKey(id.toString());
                if (key != null) {
                    fluidFlag[0] = true;
                    return key.encode();
                }
            }
        } catch (Throwable ignored) {
            // Unregistered fluid component: fall back to the item key.
        }
        StackKey key = StackKey.of(stack);
        if (key == null) return null;
        String encoded = key.encode();
        return encoded.length() > 1024 ? null : encoded;
    }
}
