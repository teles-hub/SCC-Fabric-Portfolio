package de.scc.calculator.network;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.Item;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** Survey-tool item data codec and A/B selection flow using vanilla 1.21.1 APIs. */
public final class QuarrySurveyItem extends Item {
    public static final String KEY = "SccSurvey";

    public QuarrySurveyItem(Properties properties) { super(properties); }

    @Nullable
    public static QuarrySurvey survey(ItemStack stack) {
        if (stack.isEmpty() || !(stack.getItem() instanceof QuarrySurveyItem)) return null;
        CustomData custom = stack.get(DataComponents.CUSTOM_DATA);
        if (custom == null) return null;
        CompoundTag root = custom.getUnsafe();
        if (!root.contains(KEY)) return null;
        CompoundTag data = root.getCompound(KEY);
        if (!data.contains("pos")) return null;
        ResourceLocation dimension = ResourceLocation.tryParse(data.getString("dim"));
        int[] fields = data.getIntArray("f");
        int backIndex = data.getInt("back");
        if (dimension == null || fields.length != 6 || backIndex < 0 || backIndex > 3) return null;
        return new QuarrySurvey(
                ResourceKey.create(Registries.DIMENSION, dimension),
                BlockPos.of(data.getLong("pos")),
                Direction.from2DDataValue(backIndex),
                data.getInt("tier"),
                Math.max(1, data.contains("side") ? data.getInt("side") : 32),
                Math.max(1, data.contains("size") ? data.getInt("size") : 32),
                Math.max(1, data.contains("depth") ? data.getInt("depth") : 64),
                data.contains("minY") ? data.getInt("minY") : -64,
                data.contains("maxY") ? data.getInt("maxY") : 319,
                fields,
                data.contains("a") ? BlockPos.of(data.getLong("a")) : null,
                data.contains("b") ? BlockPos.of(data.getLong("b")) : null,
                data.getBoolean("custom"));
    }

    public static void write(ItemStack stack, @Nullable QuarrySurvey survey) {
        CustomData existing = stack.get(DataComponents.CUSTOM_DATA);
        CompoundTag root = existing == null ? new CompoundTag() : existing.copyTag();
        if (survey == null) {
            root.remove(KEY);
        } else {
            CompoundTag data = new CompoundTag();
            data.putString("dim", survey.dimension().location().toString());
            data.putLong("pos", survey.core().asLong());
            data.putInt("back", survey.back().get2DDataValue());
            data.putInt("tier", survey.tier());
            data.putInt("side", survey.maxSide());
            data.putInt("size", survey.maxSize());
            data.putInt("depth", survey.maxDepth());
            data.putInt("minY", survey.minY());
            data.putInt("maxY", survey.maxY());
            data.putIntArray("f", survey.fields());
            if (survey.a() != null) data.putLong("a", survey.a().asLong());
            if (survey.b() != null) data.putLong("b", survey.b().asLong());
            if (survey.custom()) data.putBoolean("custom", true);
            root.put(KEY, data);
        }
        if (root.isEmpty()) stack.remove(DataComponents.CUSTOM_DATA);
        else stack.set(DataComponents.CUSTOM_DATA, CustomData.of(root));
    }

    public static void setFields(ItemStack stack, int[] fields) {
        QuarrySurvey current = survey(stack);
        if (current == null || fields == null || fields.length != 6) return;
        write(stack, new QuarrySurvey(current.dimension(), current.core(), current.back(),
                current.tier(), current.maxSide(), current.maxSize(), current.maxDepth(),
                current.minY(), current.maxY(), current.clampAll(fields), null, null, true));
    }

    /** Links the tool to a real Star Quarry and snapshots its current limits. */
    public static void link(ItemStack stack, StarQuarryBlockEntity quarry) {
        Level level = quarry.getLevel();
        if (level == null) return;
        QuarryTierProfile profile = QuarryTierProfile.defaults(quarry.tier());
        int[] fields = new int[6];
        for (int i = 0; i < fields.length; i++) fields[i] = quarry.field(i);
        write(stack, new QuarrySurvey(level.dimension(), quarry.getBlockPos().immutable(), quarry.back(),
                quarry.tier().ordinal(), profile.maxSide(), profile.maxSide(), profile.maxDepth(),
                level.getMinBuildHeight(), level.getMaxBuildHeight() - 1, fields, null, null, false));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null || !player.isSecondaryUseActive()) return InteractionResult.PASS;
        Level level = context.getLevel();
        if (level.isClientSide) return InteractionResult.SUCCESS;
        ItemStack stack = context.getItemInHand();
        BlockPos clicked = context.getClickedPos().immutable();

        if (level.getBlockEntity(clicked) instanceof StarQuarryBlockEntity quarry) {
            if (!quarry.mayEdit(player)) {
                say(player, Component.translatable("scc.msg.quarry.owner_only"), false);
                return InteractionResult.FAIL;
            }
            link(stack, quarry);
            QuarrySurvey linked = survey(stack);
            if (linked != null) {
                say(player, Component.translatable("scc.msg.survey.linked",
                        Component.translatable("scc.tier." + linked.sccTier().id()),
                        clicked.getX(), clicked.getY(), clicked.getZ(), linked.maxSize(), linked.maxSize()), true);
            }
            level.playSound(null, clicked, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 0.9F, 1.4F);
            return InteractionResult.CONSUME;
        }

        QuarrySurvey current = survey(stack);
        if (current == null) {
            say(player, Component.translatable("scc.msg.survey.unlinked"), false);
            return InteractionResult.FAIL;
        }
        if (!current.dimension().equals(level.dimension())) {
            say(player, Component.translatable("scc.msg.survey.dimension"), false);
            return InteractionResult.FAIL;
        }
        if (!current.reaches(clicked)) {
            say(player, Component.translatable("scc.msg.survey.reach",
                    Component.translatable("scc.tier." + current.sccTier().id())), false);
            return InteractionResult.FAIL;
        }

        if (current.a() == null || current.b() != null) {
            write(stack, new QuarrySurvey(current.dimension(), current.core(), current.back(), current.tier(),
                    current.maxSide(), current.maxSize(), current.maxDepth(), current.minY(), current.maxY(),
                    current.fields(), clicked, null, current.custom()));
            say(player, Component.translatable("scc.msg.survey.a", clicked.getX(), clicked.getY(),
                    clicked.getZ(), current.maxSize(), current.maxSize()), true);
            level.playSound(null, clicked, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.8F, 1.2F);
            return InteractionResult.CONSUME;
        }

        if (!current.fitsB(current.a(), clicked)) {
            say(player, Component.translatable("scc.msg.survey.toofar",
                    current.maxSize(), current.maxSize()), false);
            return InteractionResult.FAIL;
        }

        StarQuarryBlockEntity quarryAtCore = level.getBlockEntity(current.core()) instanceof StarQuarryBlockEntity found
                ? found : null;
        if (quarryAtCore != null && !quarryAtCore.mayEdit(player)) {
            say(player, Component.translatable("scc.msg.quarry.owner_only"), false);
            return InteractionResult.FAIL;
        }
        int[] selectedFields = current.fieldsFor(current.a(), clicked);
        QuarrySurvey completed = new QuarrySurvey(current.dimension(), current.core(), current.back(), current.tier(),
                current.maxSide(), current.maxSize(), current.maxDepth(), current.minY(), current.maxY(),
                selectedFields, current.a(), clicked, true);
        write(stack, completed);
        if (quarryAtCore != null) quarryAtCore.applySurvey(completed, player);
        QuarryArea area = completed.area();
        say(player, Component.translatable("scc.msg.survey.b",
                area.sizeX(), area.sizeZ(), area.sizeY(), area.maxY()), true);
        level.playSound(null, clicked, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.8F);
        return InteractionResult.CONSUME;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        QuarrySurvey current = survey(stack);
        if (player.isSecondaryUseActive()) {
            if (!level.isClientSide && current != null) {
                write(stack, new QuarrySurvey(current.dimension(), current.core(), current.back(), current.tier(),
                        current.maxSide(), current.maxSize(), current.maxDepth(), current.minY(), current.maxY(),
                        current.fields(), null, null, current.custom()));
                say(player, Component.translatable("scc.msg.survey.reset"), true);
            }
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (!level.isClientSide) {
            if (current == null) {
                say(player, Component.translatable("scc.msg.survey.unlinked"), false);
            } else {
                QuarryArea area = current.area();
                say(player, Component.translatable("scc.msg.survey.summary",
                        area.sizeX(), area.sizeZ(), area.sizeY(), area.maxY()), true);
            }
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        QuarrySurvey current = survey(stack);
        if (current == null) {
            tooltip.add(Component.translatable("scc.tip.survey.none").withStyle(ChatFormatting.GOLD));
        } else {
            tooltip.add(Component.translatable("scc.tip.survey.linked",
                    Component.translatable("scc.tier." + current.sccTier().id()),
                    current.core().getX(), current.core().getY(), current.core().getZ()).withStyle(ChatFormatting.GOLD));
            QuarryArea area = current.area();
            tooltip.add(Component.translatable("scc.tip.survey.area",
                    area.sizeX(), area.sizeZ(), area.sizeY(), area.maxY()).withStyle(ChatFormatting.GRAY));
            if (current.a() != null && current.b() == null) {
                tooltip.add(Component.translatable("scc.tip.survey.pointa",
                        current.a().getX(), current.a().getY(), current.a().getZ()).withStyle(ChatFormatting.AQUA));
            }
        }
        tooltip.add(Component.translatable("scc.tip.survey.link").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("scc.tip.survey.points").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("scc.tip.survey.reset").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("scc.tip.survey.slot").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static void say(Player player, Component message, boolean success) {
        player.displayClientMessage(message.copy().withStyle(success ? ChatFormatting.AQUA : ChatFormatting.RED), true);
    }
}
