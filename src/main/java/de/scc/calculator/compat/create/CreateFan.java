package de.scc.calculator.compat.create;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import de.scc.calculator.platform.PlatformCapabilities;
import de.scc.calculator.platform.PlatformUtils;
import de.scc.calculator.platform.storage.SccItemHandler;
import com.mojang.serialization.Codec;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentTarget;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.Registry;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Encased Fan station model. Ported from SCC 1.6.5 {@code compat.create.CreateFan}.
 *
 * <p>Fabric adaptation: the NeoForge mod-list check became
 * {@link PlatformUtils#isModLoaded(String)}, the NeoForge item handler became
 * {@link SccItemHandler} and {@code getCapability(ItemHandler.BLOCK, ...)}
 * became {@link PlatformCapabilities#getItemHandler}. Create is not part of the
 * build, so {@link #loaded()} is false and every reflective/air-current path
 * takes the original's absence guard.</p>
 */
public final class CreateFan {
    public static final ResourceLocation FAN = ResourceLocation.fromNamespaceAndPath("create", "encased_fan");
    public static final String WASHING = "create:fan_washing";
    public static final String BLASTING = "create:fan_blasting";
    public static final String SMOKING = "create:fan_smoking";
    public static final String HAUNTING = "create:fan_haunting";
    private static final int RANGE = 20;
    private static final int MAX_FLOATING = 16;
    private static final int CHUNK = 16;
    static final int OUT = 18;
    private static final String TAG_OWNER = "scc_fan";
    /** Fabric replacement for the original's NeoForge persistent entity data marker. */
    private static final AttachmentType<Long> OWNER = AttachmentRegistry.createPersistent(
            ResourceLocation.fromNamespaceAndPath("scc", TAG_OWNER), Codec.LONG);
    private static volatile Boolean loaded;
    public static final String TYPE_MARK = "fan>";
    private static final Map<String, Boolean> MAKES = new ConcurrentHashMap<>();
    @Nullable
    private static volatile Set<String> families;
    private static volatile boolean reflectFailed;
    private static volatile boolean prepared;
    private static Field airCurrentField;
    private static Field maxDistanceField;
    private static Method getTypeAt;
    private static Method getFlowLimit;
    private static Method getAt;
    private static Method canProcess;
    @Nullable
    private static Method process;
    @Nullable
    private static Registry<?> typeRegistry;

    private CreateFan() {
    }

    public static boolean loaded() {
        Boolean cached = loaded;
        if (cached != null) {
            return cached;
        }

        boolean present;
        try {
            present = PlatformUtils.isModLoaded("create");
        } catch (Throwable error) {
            present = false;
        }
        loaded = present;
        return present;
    }

    public static boolean couldBe(@Nullable Level level, BlockPos pos) {
        if (level == null || !loaded() || !level.isLoaded(pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        return state.isAir() || CreateKit.DEPOT.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    @Nullable
    public static String categoryOf(@Nullable String type) {
        if (type == null) {
            return null;
        }

        switch (type) {
            case "create:splashing":
                return WASHING;
            case "create:blasting":
                return BLASTING;
            case "create:smoking":
                return SMOKING;
            case "create:haunting":
                return HAUNTING;
            default:
                int split = type.indexOf(':');
                if (split > 0 && split != type.length() - 1) {
                    String namespace = type.substring(0, split);
                    return namespace + ":fan_" + family(namespace, type.substring(split + 1));
                }
                return null;
        }
    }

    static boolean sharesCategory(@Nullable String type) {
        if (type == null || categoryOf(type) == null) {
            return false;
        }
        int split = type.indexOf(':');
        String path = type.substring(split + 1);
        return !family(type.substring(0, split), path).equals(path);
    }

    public static Set<String> acceptedCategories(@Nullable String category) {
        if (category == null) {
            return Set.of();
        }
        if (category.startsWith("create:")) {
            return Set.of(category);
        }

        int split = category.indexOf(':');
        String path = category.substring(split + 1);
        return !path.startsWith("fan_") ? Set.of(category)
                : Set.of(category, category.substring(0, split + 1) + path.substring(4));
    }

    public static boolean makes(@Nullable Level level, String type, ItemStack input, ItemStack output) {
        if (level == null || input.isEmpty() || output.isEmpty() || reflectFailed) {
            return true;
        }

        String cacheKey = type + "|" + BuiltInRegistries.ITEM.getKey(input.getItem())
                + "|" + BuiltInRegistries.ITEM.getKey(output.getItem());
        Boolean cached = MAKES.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        boolean result;
        try {
            prepare();
            ResourceLocation id = ResourceLocation.tryParse(type);
            Object processing = id != null && typeRegistry != null ? typeRegistry.get(id) : null;
            if (processing == null || process == null) {
                return true;
            }

            Object produced = process.invoke(processing, input.copyWithCount(1), level);
            result = false;
            if (produced instanceof List<?> list) {
                for (Object element : list) {
                    if (element instanceof ItemStack stack && ItemStack.isSameItem(stack, output)) {
                        result = true;
                    }
                }
            }
        } catch (Throwable error) {
            return true;
        }

        MAKES.put(cacheKey, result);
        return result;
    }

    private static String family(String namespace, String path) {
        int split = path.indexOf('_');
        if (split <= 0) {
            return path;
        }

        Set<String> known = families;
        if (known == null) {
            HashMap<String, Integer> counts = new HashMap<>();
            Registry<?> registry = typeRegistry;
            if (registry == null) {
                try {
                    registry = (Registry<?>) BuiltInRegistries.REGISTRY
                            .get(ResourceLocation.fromNamespaceAndPath("create", "fan_processing_type"));
                } catch (Throwable error) {
                    registry = null;
                }
            }

            if (registry == null) {
                return path;
            }

            for (Object element : registry.keySet()) {
                ResourceLocation id = (ResourceLocation) element;
                int underscore = id.getPath().indexOf('_');
                if (underscore > 0) {
                    counts.merge(id.getNamespace() + ":" + id.getPath().substring(0, underscore), 1, Integer::sum);
                }
            }

            HashSet<String> repeated = new HashSet<>();
            counts.forEach((id, count) -> {
                if (count > 1) {
                    repeated.add(id);
                }
            });
            known = repeated;
            if (!registry.keySet().isEmpty()) {
                families = known;
            }
        }

        String prefix = path.substring(0, split);
        return known.contains(namespace + ":" + prefix) ? prefix : path;
    }

    public static Component label(String type) {
        int split = type.indexOf(':');
        String namespace = split > 0 ? type.substring(0, split) : "create";
        String path = type.substring(split + 1);
        String key = "scc.fan.type." + path;
        Language language = Language.getInstance();
        MutableComponent label;
        if (language.has(key)) {
            label = Component.translatable(key);
        } else if (language.has("recipe." + namespace + "." + path)) {
            label = Component.translatable("recipe." + namespace + "." + path);
        } else if (language.has(namespace + ".recipe." + path)) {
            label = Component.translatable(namespace + ".recipe." + path);
        } else {
            label = Component.literal(pretty(path.startsWith("fan_") ? path.substring(4) : path));
        }
        return Component.translatable("scc.fan.station", label);
    }

    private static String pretty(String value) {
        StringBuilder text = new StringBuilder();
        for (String part : value.split("_")) {
            if (!part.isEmpty()) {
                if (text.length() > 0) {
                    text.append(' ');
                }
                text.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return text.toString();
    }

    @Nullable
    public static Stream find(@Nullable Level level, BlockPos pos) {
        if (!couldBe(level, pos)) {
            return null;
        }

        boolean overDepot = !level.getBlockState(pos).isAir();
        Stream best = null;
        for (int offset = 0; offset <= (overDepot ? 1 : 0); offset++) {
            BlockPos start = pos.above(offset);
            for (Direction direction : Direction.values()) {
                Stream stream = along(level, start, direction, overDepot);
                if (stream != null && (best == null || stream.live() && !best.live())) {
                    best = stream;
                }
            }
        }
        return best;
    }

    @Nullable
    private static Stream along(Level level, BlockPos pos, Direction direction, boolean overDepot) {
        for (int distance = 1; distance <= RANGE; distance++) {
            BlockPos next = pos.relative(direction, distance);
            if (!level.isLoaded(next)) {
                return null;
            }

            BlockState state = level.getBlockState(next);
            if (FAN.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()))) {
                if (state.hasProperty(BlockStateProperties.FACING)
                        && state.getValue(BlockStateProperties.FACING) == direction.getOpposite()) {
                    return streamOf(level, next, direction.getOpposite(), distance, overDepot);
                }
                return null;
            }
        }
        return null;
    }

    @Nullable
    private static Stream streamOf(Level level, BlockPos fanPos, Direction direction, int distance, boolean overDepot) {
        if (reflectFailed) {
            return null;
        }

        try {
            prepare();
            BlockEntity entity = level.getBlockEntity(fanPos);
            Object airCurrent = entity != null && airCurrentField != null
                    && airCurrentField.getDeclaringClass().isInstance(entity) ? airCurrentField.get(entity) : null;
            float maxDistance = airCurrent == null ? 0.0F : maxDistanceField.getFloat(airCurrent);
            float reach = overDepot ? distance - 1.0F : distance - 0.5F;
            Object processing;
            boolean live;
            if (airCurrent != null && maxDistance > 0.0F) {
                processing = getTypeAt.invoke(airCurrent, reach);
                live = true;
            } else {
                float flowLimit = ((Number) getFlowLimit.invoke(null, level, fanPos, 20.0F, direction)).floatValue();
                if (reach > flowLimit) {
                    return null;
                }

                processing = null;
                for (int step = 1; step <= distance; step++) {
                    Object type = getAt.invoke(null, level, fanPos.relative(direction, step));
                    if (type != null) {
                        processing = type;
                    }
                }
                live = false;
            }

            String type = typeId(processing);
            String category = categoryOf(type);
            return category == null ? null : new Stream(fanPos, distance, overDepot, type, category, live, processing);
        } catch (Throwable error) {
            reflectFailed = true;
            SccLog.caught("create", "Encased Fan air current - SCC cannot read fan streams with this Create version", error);
            return null;
        }
    }

    private static void prepare() throws ReflectiveOperationException {
        if (prepared) {
            return;
        }

        synchronized (CreateFan.class) {
            if (prepared) {
                return;
            }

            ClassLoader loader = CreateFan.class.getClassLoader();
            Class<?> fan = Class.forName("com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity", false, loader);
            Class<?> air = Class.forName("com.simibubi.create.content.kinetics.fan.AirCurrent", false, loader);
            Class<?> processing = Class.forName("com.simibubi.create.content.kinetics.fan.processing.FanProcessingType", false, loader);
            airCurrentField = fan.getField("airCurrent");
            maxDistanceField = air.getField("maxDistance");
            getTypeAt = air.getMethod("getTypeAt", float.class);
            getFlowLimit = air.getMethod("getFlowLimit", Level.class, BlockPos.class, float.class, Direction.class);
            getAt = processing.getMethod("getAt", Level.class, BlockPos.class);
            canProcess = processing.getMethod("canProcess", ItemStack.class, Level.class);
            try {
                process = processing.getMethod("process", ItemStack.class, Level.class);
            } catch (NoSuchMethodException missing) {
                process = null;
            }
            typeRegistry = (Registry<?>) BuiltInRegistries.REGISTRY
                    .get(ResourceLocation.fromNamespaceAndPath("create", "fan_processing_type"));
            prepared = true;
        }
    }

    @Nullable
    private static String typeId(@Nullable Object processing) {
        if (processing == null) {
            return null;
        }

        if (typeRegistry != null) {
            ResourceLocation id = ((Registry<Object>) typeRegistry).getKey(processing);
            if (id != null) {
                return id.toString();
            }
        }

        String simple = processing.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        for (String name : new String[]{"splashing", "blasting", "smoking", "haunting"}) {
            if (simple.startsWith(name)) {
                return "create:" + name;
            }
        }
        return null;
    }

    private static boolean canProcess(Stream stream, ItemStack stack, Level level) {
        if (stream.processing() == null || canProcess == null) {
            return true;
        }

        try {
            return Boolean.TRUE.equals(canProcess.invoke(stream.processing(), stack.copyWithCount(1), level));
        } catch (Throwable error) {
            return true;
        }
    }

    private static boolean yieldsExpected(Stream stream, ItemStack input, ItemStack expected, Level level) {
        if (expected.isEmpty() || stream.processing() == null || process == null) {
            return true;
        }
        if (!sharesCategory(stream.type())) {
            return true;
        }

        try {
            Object produced = process.invoke(stream.processing(), input.copyWithCount(1), level);
            if (produced instanceof List<?> list) {
                for (Object element : list) {
                    if (element instanceof ItemStack stack && ItemStack.isSameItem(stack, expected)) {
                        return true;
                    }
                }
                return false;
            }
            return false;
        } catch (Throwable error) {
            return true;
        }
    }

    private static int timeLeft(ItemEntity entity) {
        // Create's per-entity processing NBT is NeoForge persistent data; the
        // Fabric entity model carries none and Create is not in this build, so
        // the original's "no data" answer applies.
        return Integer.MAX_VALUE;
    }

    public static boolean shadowed(@Nullable Level level, SccRecipe recipe) {
        if (level == null || !loaded()) {
            return false;
        }

        String type = recipe.typeId().toString();
        boolean fanType = recipe.typeId().getPath().startsWith("fan_")
                || "create:haunting".equals(type) || "create:splashing".equals(type);
        if (!fanType || recipe.inputs().size() != 1) {
            return false;
        }

        ResourceLocation id = ResourceLocation.tryParse(recipe.id());
        if (id == null) {
            return false;
        }

        try {
            RecipeManager manager = level.getRecipeManager();
            RecipeHolder<?> holder = manager.byKey(id).orElse(null);
            if (holder == null) {
                return false;
            }

            RecipeType<?> recipeType = holder.value().getType();
            ResourceLocation typeId = BuiltInRegistries.RECIPE_TYPE.getKey(recipeType);
            if (typeId == null || "minecraft".equals(typeId.getNamespace())) {
                return false;
            }

            String winner = null;
            for (StackKey option : recipe.inputs().get(0).options()) {
                ItemStack input = option.display().copyWithCount(1);
                @SuppressWarnings({"unchecked", "rawtypes"})
                Optional<RecipeHolder<?>> found = (Optional) manager.getRecipeFor(
                        (RecipeType) recipeType, new SingleRecipeInput(input), level);
                if (found.isEmpty()) {
                    return false;
                }

                ResourceLocation foundId = found.get().id();
                if (foundId.equals(id)) {
                    return false;
                }
                winner = foundId.toString();
            }

            if (winner == null) {
                return false;
            }

            SccLog.info("recipes", "fan recipe " + recipe.id() + " left out - Create runs " + winner + " for the same input");
            return true;
        } catch (Throwable error) {
            return false;
        }
    }

    public static final class Station implements SccItemHandler {
        private final Supplier<Level> level;
        private final Supplier<BlockPos> owner;
        private final Supplier<BlockPos> front;
        private final BooleanSupplier otherWorker;
        private final Runnable changed;
        private final Supplier<ItemStack> expected;
        private final List<Floating> floating = new ArrayList<>();
        private final NonNullList<ItemStack> out = NonNullList.withSize(OUT, ItemStack.EMPTY);
        private ItemStack depotInput = ItemStack.EMPTY;
        private long freshUntil = Long.MIN_VALUE;
        @Nullable
        private Stream cached;
        private long cachedAt = Long.MIN_VALUE;
        @Nullable
        private BlockPos cachedFront;
        private static final int RECHECK = 10;

        public Station(Supplier<Level> level, Supplier<BlockPos> owner, Supplier<BlockPos> front,
                       BooleanSupplier otherWorker, Runnable changed) {
            this(level, owner, front, otherWorker, changed, () -> ItemStack.EMPTY);
        }

        public Station(Supplier<Level> level, Supplier<BlockPos> owner, Supplier<BlockPos> front,
                       BooleanSupplier otherWorker, Runnable changed, Supplier<ItemStack> expected) {
            this.level = level;
            this.owner = owner;
            this.front = front;
            this.otherWorker = otherWorker;
            this.changed = changed;
            this.expected = expected;
        }

        @Nullable
        public Stream current() {
            Level currentLevel = level.get();
            if (currentLevel == null) {
                return null;
            }

            BlockPos currentFront = front.get();
            long now = currentLevel.getGameTime();
            if (currentFront.equals(cachedFront) && now >= cachedAt && now - cachedAt < RECHECK) {
                return cached;
            }

            cachedFront = currentFront;
            cachedAt = now;
            Stream stream = CreateFan.find(currentLevel, currentFront);
            if (stream != null && stream.depot() && otherWorker.getAsBoolean()) {
                stream = null;
            }

            cached = stream;
            return stream;
        }

        public boolean applies() {
            return current() != null || holdsSomething();
        }

        private boolean holdsSomething() {
            if (!floating.isEmpty()) {
                return true;
            }
            for (ItemStack stack : out) {
                if (!stack.isEmpty()) {
                    return true;
                }
            }
            return false;
        }

        @Nullable
        public String category() {
            Stream stream = current();
            return stream == null ? null : stream.category();
        }

        public Set<String> limit() {
            Stream stream = current();
            if (stream == null) {
                return Set.of();
            }

            TreeSet<String> limits = new TreeSet<>(CreateFan.acceptedCategories(stream.category()));
            if (CreateFan.sharesCategory(stream.type())) {
                limits.add(TYPE_MARK + stream.type());
            }
            return limits;
        }

        public boolean runs(ItemStack input, ItemStack output) {
            Stream stream = current();
            return stream != null && CreateFan.sharesCategory(stream.type())
                    ? CreateFan.makes(level.get(), stream.type(), input, output)
                    : true;
        }

        private Vec3 spot() {
            BlockPos frontPos = front.get();
            return new Vec3(frontPos.getX() + 0.5, frontPos.getY() + 0.375, frontPos.getZ() + 0.5);
        }

        @Nullable
        private SccItemHandler depot() {
            Level currentLevel = level.get();
            if (currentLevel == null) {
                return null;
            }

            BlockPos pos = front.get();
            return currentLevel.isLoaded(pos) && CreateKit.DEPOT.equals(CreateKit.idAt(currentLevel, pos))
                    ? PlatformCapabilities.getItemHandler(currentLevel, pos, null) : null;
        }

        private boolean isOurs(ItemEntity entity) {
            Long attached = ((AttachmentTarget) entity).getAttached(OWNER);
            return attached != null && attached == owner.get().asLong();
        }

        public void tick() {
            Level currentLevel = level.get();
            if (!(currentLevel instanceof ServerLevel server)) {
                return;
            }

            long now = server.getGameTime();
            if (floating.isEmpty() && now > freshUntil) {
                return;
            }

            BlockPos frontPos = front.get();
            if (!server.isPositionEntityTicking(frontPos)) {
                return;
            }

            Vec3 center = spot();
            AABB area = new AABB(frontPos).inflate(3.0);
            HashSet<UUID> seen = new HashSet<>();
            boolean dirty = false;
            for (ItemEntity entity : server.getEntitiesOfClass(ItemEntity.class, area,
                    candidate -> candidate.isAlive() && !candidate.getItem().isEmpty())) {
                if (isOurs(entity)) {
                    Floating tracked = find(entity.getUUID());
                    ItemStack original = tracked == null ? ItemStack.EMPTY : tracked.original();
                    boolean changed = !original.isEmpty()
                            && !ItemStack.isSameItemSameComponents(entity.getItem(), original)
                            || CreateFan.timeLeft(entity) <= 0;
                    if (changed && store(entity.getItem().copy(), true)) {
                        store(entity.getItem().copy(), false);
                        entity.discard();
                        freshUntil = now + 8L;
                        dirty = true;
                    } else {
                        seen.add(entity.getUUID());
                        if (tracked == null) {
                            floating.add(new Floating(entity.getUUID(), entity.getItem().copy()));
                        }
                        pin(entity, center);
                    }
                } else if (now <= freshUntil && entity.tickCount <= 10 && !entity.hasPickUpDelay()
                        && entity.position().distanceTo(center) < 1.5
                        && store(entity.getItem().copy(), true)) {
                    store(entity.getItem().copy(), false);
                    entity.discard();
                    dirty = true;
                }
            }

            if (floating.removeIf(item -> !seen.contains(item.id()))) {
                dirty = true;
            }

            if (dirty) {
                changed.run();
            }
        }

        @Nullable
        private Floating find(UUID id) {
            for (Floating item : floating) {
                if (item.id().equals(id)) {
                    return item;
                }
            }
            return null;
        }

        private static void pin(ItemEntity entity, Vec3 target) {
            if (entity.position().distanceToSqr(target) > 1.0E-4) {
                entity.setPos(target);
            }
            entity.setDeltaMovement(Vec3.ZERO);
            entity.setNoGravity(true);
            if (entity.level() instanceof ServerLevel server) {
                server.getChunkSource().broadcast(entity, new ClientboundTeleportEntityPacket(entity));
                server.getChunkSource().broadcast(entity, new ClientboundSetEntityMotionPacket(entity));
            }
        }

        private boolean store(ItemStack stack, boolean simulate) {
            int left = stack.getCount();
            for (int slot = 0; slot < OUT && left > 0; slot++) {
                ItemStack current = out.get(slot);
                if (!current.isEmpty() && ItemStack.isSameItemSameComponents(current, stack)) {
                    int moved = Math.min(current.getMaxStackSize() - current.getCount(), left);
                    if (moved > 0) {
                        if (!simulate) {
                            current.grow(moved);
                        }
                        left -= moved;
                    }
                }
            }

            for (int slot = 0; slot < OUT && left > 0; slot++) {
                if (out.get(slot).isEmpty()) {
                    int moved = Math.min(stack.getMaxStackSize(), left);
                    if (!simulate) {
                        out.set(slot, stack.copyWithCount(moved));
                    }
                    left -= moved;
                }
            }
            return left <= 0;
        }

        @Override
        public int getSlots() {
            return OUT + 1;
        }

        private ItemStack floatingView() {
            if (floating.isEmpty()) {
                return ItemStack.EMPTY;
            }

            ItemStack first = floating.get(0).original();
            int count = 0;
            for (Floating item : floating) {
                if (ItemStack.isSameItemSameComponents(item.original(), first)) {
                    count += item.original().getCount();
                }
            }
            return first.copyWithCount(count);
        }

        private boolean depotHoldsInput(ItemStack stack) {
            return !stack.isEmpty() && !depotInput.isEmpty() && ItemStack.isSameItemSameComponents(stack, depotInput);
        }

        @Override
        public ItemStack getStackInSlot(int slot) {
            SccItemHandler depot = depot();
            if (depot != null) {
                ItemStack first = depot.getSlots() > 0 ? depot.getStackInSlot(0) : ItemStack.EMPTY;
                if (slot == 0) {
                    return depotHoldsInput(first) ? first : ItemStack.EMPTY;
                }
                if (slot == 1) {
                    return depotHoldsInput(first) ? ItemStack.EMPTY : first;
                }
                if (slot - 1 < depot.getSlots()) {
                    return depot.getStackInSlot(slot - 1);
                }

                int outSlot = slot - 1 - depot.getSlots();
                return outSlot >= 0 && outSlot < OUT ? out.get(outSlot) : ItemStack.EMPTY;
            }

            if (slot == 0) {
                return floatingView();
            }
            int outSlot = slot - 1;
            return outSlot >= 0 && outSlot < OUT ? out.get(outSlot) : ItemStack.EMPTY;
        }

        @Override
        public void setStackInSlot(int slot, ItemStack stack) {
            throw new UnsupportedOperationException("fan station is driven by its air current");
        }

        @Override
        public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
            if (slot != 0 || stack.isEmpty()) {
                return stack;
            }

            Level currentLevel = level.get();
            Stream stream = current();
            if (currentLevel == null || currentLevel.isClientSide || stream == null || !stream.live()) {
                return stack;
            }
            if (!CreateFan.canProcess(stream, stack, currentLevel)) {
                return stack;
            }

            ItemStack wanted = expected.get();
            if (!CreateFan.yieldsExpected(stream, stack, wanted == null ? ItemStack.EMPTY : wanted, currentLevel)) {
                return stack;
            }

            if (stream.depot()) {
                SccItemHandler depot = depot();
                if (depot == null) {
                    return stack;
                }
                for (int index = 0; index < depot.getSlots(); index++) {
                    if (!depot.getStackInSlot(index).isEmpty()) {
                        return stack;
                    }
                }

                ItemStack remainder = depot.insertItem(0, stack, simulate);
                if (!simulate && remainder.getCount() < stack.getCount()) {
                    depotInput = stack.copyWithCount(1);
                    changed.run();
                }
                return remainder;
            }

            if (!floating.isEmpty() && !ItemStack.isSameItemSameComponents(floating.get(0).original(), stack)) {
                return stack;
            }

            int capacity = (MAX_FLOATING - floating.size()) * CHUNK;
            if (capacity <= 0) {
                return stack;
            }

            int moved = Math.min(capacity, stack.getCount());
            if (!simulate) {
                Vec3 center = spot();
                int left = moved;
                while (left > 0) {
                    int batch = Math.min(CHUNK, left);
                    ItemStack piece = stack.copyWithCount(batch);
                    ItemEntity entity = new ItemEntity(currentLevel, center.x, center.y, center.z,
                            piece.copy(), 0.0, 0.0, 0.0);
                    entity.setNeverPickUp();
                    entity.setUnlimitedLifetime();
                    entity.setNoGravity(true);
                    ((AttachmentTarget) entity).setAttached(OWNER, owner.get().asLong());
                    currentLevel.addFreshEntity(entity);
                    floating.add(new Floating(entity.getUUID(), piece));
                    left -= batch;
                }
                changed.run();
            }
            return stack.copyWithCount(stack.getCount() - moved);
        }

        @Override
        public ItemStack extractItem(int slot, int amount, boolean simulate) {
            if (amount <= 0) {
                return ItemStack.EMPTY;
            }

            Stream stream = current();
            boolean live = stream != null && stream.live();
            SccItemHandler depot = depot();
            if (depot != null) {
                ItemStack first = depot.getSlots() > 0 ? depot.getStackInSlot(0) : ItemStack.EMPTY;
                if (slot == 0) {
                    return depotHoldsInput(first) && !live ? depot.extractItem(0, amount, simulate) : ItemStack.EMPTY;
                }
                if (slot == 1) {
                    return depotHoldsInput(first) ? ItemStack.EMPTY : depot.extractItem(0, amount, simulate);
                }
                return slot - 1 < depot.getSlots()
                        ? depot.extractItem(slot - 1, amount, simulate)
                        : takeOut(slot - 1 - depot.getSlots(), amount, simulate);
            }

            if (slot == 0) {
                return !live && !floating.isEmpty() ? takeFloating(amount, simulate) : ItemStack.EMPTY;
            }
            return takeOut(slot - 1, amount, simulate);
        }

        private ItemStack takeOut(int slot, int amount, boolean simulate) {
            if (slot < 0 || slot >= OUT) {
                return ItemStack.EMPTY;
            }

            ItemStack current = out.get(slot);
            if (current.isEmpty()) {
                return ItemStack.EMPTY;
            }

            int taken = Math.min(amount, current.getCount());
            ItemStack result = current.copyWithCount(taken);
            if (!simulate) {
                current.shrink(taken);
                if (current.isEmpty()) {
                    out.set(slot, ItemStack.EMPTY);
                }
                changed.run();
            }
            return result;
        }

        private ItemStack takeFloating(int amount, boolean simulate) {
            Level currentLevel = level.get();
            if (!(currentLevel instanceof ServerLevel server)) {
                return ItemStack.EMPTY;
            }

            ItemStack first = floating.get(0).original();
            int taken = 0;
            Iterator<Floating> iterator = floating.iterator();
            while (iterator.hasNext() && taken < amount) {
                Floating tracked = iterator.next();
                if (!ItemStack.isSameItemSameComponents(tracked.original(), first)) {
                    continue;
                }
                if (!(server.getEntity(tracked.id()) instanceof ItemEntity entity) || !entity.isAlive()) {
                    continue;
                }

                ItemStack current = entity.getItem();
                if (!ItemStack.isSameItemSameComponents(current, first)) {
                    continue;
                }

                int moved = Math.min(amount - taken, current.getCount());
                taken += moved;
                if (!simulate) {
                    if (moved >= current.getCount()) {
                        entity.discard();
                        iterator.remove();
                    } else {
                        entity.setItem(current.copyWithCount(current.getCount() - moved));
                    }
                }
            }

            if (taken > 0 && !simulate) {
                changed.run();
            }
            return taken <= 0 ? ItemStack.EMPTY : first.copyWithCount(taken);
        }

        @Override
        public int getSlotLimit(int slot) {
            return 64;
        }

        @Override
        public boolean isItemValid(int slot, ItemStack stack) {
            if (slot != 0) {
                return false;
            }

            Level currentLevel = level.get();
            Stream stream = current();
            return currentLevel != null && stream != null && CreateFan.canProcess(stream, stack, currentLevel);
        }

        public List<ItemStack> drain() {
            ArrayList<ItemStack> result = new ArrayList<>();
            for (int slot = 0; slot < OUT; slot++) {
                if (!out.get(slot).isEmpty()) {
                    result.add(out.get(slot).copy());
                    out.set(slot, ItemStack.EMPTY);
                }
            }

            Level currentLevel = level.get();
            if (currentLevel instanceof ServerLevel server) {
                for (Floating tracked : floating) {
                    if (server.getEntity(tracked.id()) instanceof ItemEntity entity && entity.isAlive()) {
                        ItemEntity dropped = new ItemEntity(server, entity.getX(), entity.getY(), entity.getZ(),
                                entity.getItem().copy());
                        dropped.setDefaultPickUpDelay();
                        entity.discard();
                        server.addFreshEntity(dropped);
                    }
                }
            }

            floating.clear();
            depotInput = ItemStack.EMPTY;
            return result;
        }

        public void save(CompoundTag tag, Provider registries) {
            if (!holdsSomething() && depotInput.isEmpty()) {
                return;
            }

            CompoundTag data = new CompoundTag();
            ContainerHelper.saveAllItems(data, out, true, registries);
            ListTag list = new ListTag();
            for (Floating tracked : floating) {
                CompoundTag entry = new CompoundTag();
                entry.putUUID("id", tracked.id());
                entry.put("item", tracked.original().save(registries));
                list.add(entry);
            }

            data.put("floating", list);
            if (!depotInput.isEmpty()) {
                data.put("depot", depotInput.save(registries));
            }
            tag.put("fan", data);
        }

        public void load(CompoundTag tag, Provider registries) {
            for (int slot = 0; slot < OUT; slot++) {
                out.set(slot, ItemStack.EMPTY);
            }
            floating.clear();
            depotInput = ItemStack.EMPTY;
            if (!tag.contains("fan", 10)) {
                return;
            }

            CompoundTag data = tag.getCompound("fan");
            ContainerHelper.loadAllItems(data, out, registries);
            ListTag list = data.getList("floating", 10);
            for (int index = 0; index < list.size(); index++) {
                CompoundTag entry = list.getCompound(index);
                if (entry.hasUUID("id")) {
                    ItemStack stack = ItemStack.parseOptional(registries, entry.getCompound("item"));
                    if (!stack.isEmpty()) {
                        floating.add(new Floating(entry.getUUID("id"), stack));
                    }
                }
            }

            if (data.contains("depot")) {
                depotInput = ItemStack.parseOptional(registries, data.getCompound("depot"));
            }
        }

        private record Floating(UUID id, ItemStack original) {
        }
    }

    public record Stream(BlockPos fan, int distance, boolean depot, String type, String category,
                         boolean live, @Nullable Object processing) {
    }
}
