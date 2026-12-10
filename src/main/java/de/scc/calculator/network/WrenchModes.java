package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import de.scc.calculator.registry.SccDataComponents;
import de.scc.calculator.registry.SccItems;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.BlockHitResult;
import org.jetbrains.annotations.Nullable;

/**
 * Wrench-mode bookkeeping, ported from SCC 1.6.5.
 *
 * <p>The wrench stores the chosen item id in the {@code wrench_mode} data
 * component and lends its click to that item. The ring lists every item on an
 * item tag whose path contains {@code wrench}, filtered by whether the item has
 * its own click code. Items that share one of our tags still work without a
 * choice; the rest are unreachable and only counted.</p>
 *
 * <p>Fabric adaptation: there is no {@code Item#onItemUseFirst} hook, so an
 * item qualifies by overriding {@code useOn} and {@link #forward} only calls
 * that method.</p>
 */
public final class WrenchModes {
    private static final Set<Item> BROKEN = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> BUSY = new ThreadLocal<>();
    private static volatile int hiddenCount;
    private static final Set<String> EXCEPTIONS = Set.of("ae2:network_tool");
    private static final AtomicBoolean LOGGED = new AtomicBoolean();

    private WrenchModes() {
    }

    public static List<Item> all() {
        LinkedHashSet<Item> reachable = new LinkedHashSet<>();
        reachable.add(SccItems.WRENCH.get());
        List<Item> candidates = new ArrayList<>();
        List<TagKey<Item>> wrenchTags = new ArrayList<>();

        try {
            BuiltInRegistries.ITEM.getTagNames()
                    .filter(tag -> tag.location().getPath().contains("wrench"))
                    .forEach(wrenchTags::add);
        } catch (Throwable ignored) {
            wrenchTags.add(TagKey.create(Registries.ITEM,
                    ResourceLocation.fromNamespaceAndPath("c", "tools/wrench")));
        }

        for (TagKey<Item> tag : wrenchTags) {
            for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                Item item = holder.value();
                if (item != SccItems.WRENCH.get() && !candidates.contains(item)) {
                    candidates.add(item);
                }
            }
        }

        candidates.sort(Comparator.comparing(item -> String.valueOf(BuiltInRegistries.ITEM.getKey(item))));
        List<Item> usable = new ArrayList<>();
        List<Item> sharedTag = new ArrayList<>();
        List<Item> unreachable = new ArrayList<>();
        Set<TagKey<Item>> ownTags = new HashSet<>();

        for (TagKey<Item> tag : wrenchTags) {
            for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                if (holder.value() == SccItems.WRENCH.get()) {
                    ownTags.add(tag);
                }
            }
        }

        for (Item item : candidates) {
            if (usable(item)) {
                usable.add(item);
            } else if (sharesTag(item, wrenchTags, ownTags)) {
                sharedTag.add(item);
            } else {
                unreachable.add(item);
            }
        }

        reachable.addAll(usable);
        List<Item> result = List.copyOf(reachable);
        hiddenCount = sharedTag.size();
        if (LOGGED.compareAndSet(false, true)) {
            SccLog.warn("wrench", "in the menu because of own click code (" + result.size() + "): " + names(result));
            SccLog.warn("wrench", "no own click code but a shared tag - works without a choice (" + sharedTag.size() + "): " + names(sharedTag));
            SccLog.warn("wrench", "neither - not reachable by us (" + unreachable.size() + "): " + names(unreachable));
        }

        return result;
    }

    public static int hidden() {
        return hiddenCount;
    }

    private static String names(List<Item> items) {
        StringBuilder builder = new StringBuilder();

        for (Item item : items) {
            if (builder.length() > 0) {
                builder.append(", ");
            }

            builder.append(BuiltInRegistries.ITEM.getKey(item));
        }

        return builder.length() == 0 ? "-" : builder.toString();
    }

    private static boolean sharesTag(Item item, List<TagKey<Item>> tags, Set<TagKey<Item>> ownTags) {
        for (TagKey<Item> tag : tags) {
            if (ownTags.contains(tag)) {
                for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) {
                    if (holder.value() == item) {
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private static boolean usable(Item item) {
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
        return id != null && EXCEPTIONS.contains(id.toString())
                ? false
                : declaresOwn(item, "useOn", UseOnContext.class);
    }

    private static boolean declaresOwn(Item item, String name, Class<?>... arguments) {
        try {
            Method method = item.getClass().getMethod(name, arguments);
            return method.getDeclaringClass() != Item.class;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean known(@Nullable Item item) {
        return item != null && all().contains(item);
    }

    @Nullable
    public static Item selected(ItemStack stack) {
        ResourceLocation id = stack.get(SccDataComponents.WRENCH_MODE.get());
        if (id == null) {
            return null;
        }

        Item item = BuiltInRegistries.ITEM.get(id);
        return item != Items.AIR && item != SccItems.WRENCH.get() ? item : null;
    }

    public static void select(ItemStack stack, @Nullable Item item) {
        if (item != null && item != SccItems.WRENCH.get()) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
            if (id != null) {
                stack.set(SccDataComponents.WRENCH_MODE.get(), id);
            }
        } else {
            stack.remove(SccDataComponents.WRENCH_MODE.get());
        }
    }

    public static boolean lending(ItemStack stack) {
        Item selected = selected(stack);
        return selected != null && selected != SccItems.WRENCH.get() && !BROKEN.contains(selected);
    }

    @Nullable
    public static InteractionResult forward(ItemStack stack, UseOnContext context) {
        Item chosen = selected(stack);
        if (chosen == null || BROKEN.contains(chosen)) {
            return null;
        }

        Player player = context.getPlayer();
        if (player == null) {
            return null;
        }

        if (Boolean.TRUE.equals(BUSY.get())) {
            return null;
        }

        ItemStack borrowed = new ItemStack(chosen);
        BlockHitResult hit = new BlockHitResult(context.getClickLocation(), context.getClickedFace(),
                context.getClickedPos(), context.isInside());
        UseOnContext forwarded = new UseOnContext(context.getLevel(), player, context.getHand(), borrowed, hit);
        ItemStack held = player.getItemInHand(context.getHand());
        BUSY.set(Boolean.TRUE);
        player.setItemInHand(context.getHand(), borrowed);

        try {
            // Fabric has no Item#onItemUseFirst; useOn is the only click hook.
            InteractionResult result = chosen.useOn(forwarded);
            return result != InteractionResult.PASS ? result : null;
        } catch (Throwable error) {
            BROKEN.add(chosen);
            SccLog.warn("wrench", "forwarding to " + BuiltInRegistries.ITEM.getKey(chosen)
                    + " failed - this choice stays silent until restart: " + error);
            return null;
        } finally {
            player.setItemInHand(context.getHand(), held);
            BUSY.remove();
        }
    }
}
