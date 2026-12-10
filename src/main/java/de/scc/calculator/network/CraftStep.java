package de.scc.calculator.network;

import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public record CraftStep(
        String recipeId,
        ResourceLocation typeId,
        StackKey output,
        int outputCount,
        long crafts,
        List<CraftStep.Ing> inputs,
        String machineId,
        List<CraftStep.Fluid> fluids,
        List<CraftStep.Chem> chemicals,
        float chance,
        long want,
        List<CraftStep.Ing> returns,
        boolean pinned,
        List<String> others
) {
    public static final ResourceLocation AE2 = ResourceLocation.fromNamespaceAndPath("scc", "ae2");
    public static final ResourceLocation RS = ResourceLocation.fromNamespaceAndPath("scc", "rs");
    private static final Set<String> IN_WORLD = Set.of("ae2:transform", "ae2:item_transformation");

    public CraftStep {
        returns = returns == null ? List.of() : List.copyOf(returns);
        others = others == null ? List.of() : List.copyOf(others);
        if (!(chance > 0.0F) || chance >= 1.0F) {
            chance = 1.0F;
            want = 0L;
        } else if (want <= 0L) {
            want = Math.max(1L, (long) Math.floor((double) Math.max(1L, crafts) * Math.max(1, outputCount) * chance));
        }
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs,
            String machineId,
            List<CraftStep.Fluid> fluids,
            List<CraftStep.Chem> chemicals,
            float chance,
            long want,
            List<CraftStep.Ing> returns,
            boolean pinned
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, machineId, fluids, chemicals, chance, want, returns, pinned, List.of());
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs,
            String machineId,
            List<CraftStep.Fluid> fluids,
            List<CraftStep.Chem> chemicals,
            float chance,
            long want,
            List<CraftStep.Ing> returns
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, machineId, fluids, chemicals, chance, want, returns, false);
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs,
            String machineId,
            List<CraftStep.Fluid> fluids,
            List<CraftStep.Chem> chemicals,
            float chance,
            long want
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, machineId, fluids, chemicals, chance, want, List.of());
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs,
            String machineId,
            List<CraftStep.Fluid> fluids,
            List<CraftStep.Chem> chemicals
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, machineId, fluids, chemicals, 1.0F, 0L);
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs,
            String machineId,
            List<CraftStep.Fluid> fluids
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, machineId, fluids, List.of());
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, "", List.of(), List.of());
    }

    public CraftStep(
            String recipeId,
            ResourceLocation typeId,
            StackKey output,
            int outputCount,
            long crafts,
            List<CraftStep.Ing> inputs,
            String machineId
    ) {
        this(recipeId, typeId, output, outputCount, crafts, inputs, machineId, List.of(), List.of());
    }

    public CraftStep withCrafts(long crafts) {
        long want = this.chancy()
                ? Math.max(1L, Math.round((double) this.want * Math.max(1L, crafts) / Math.max(1L, this.crafts)))
                : 0L;
        return this.withCrafts(crafts, want);
    }

    public CraftStep withCrafts(long crafts, long want) {
        return new CraftStep(
                this.recipeId,
                this.typeId,
                this.output,
                this.outputCount,
                Math.max(1L, crafts),
                this.inputs,
                this.machineId,
                this.fluids,
                this.chemicals,
                this.chance,
                this.chancy() ? Math.max(1L, want) : 0L,
                this.returns,
                this.pinned,
                this.others
        );
    }

    public CraftStep withPinned(boolean pinned) {
        return pinned == this.pinned
                ? this
                : new CraftStep(
                        this.recipeId,
                        this.typeId,
                        this.output,
                        this.outputCount,
                        this.crafts,
                        this.inputs,
                        this.machineId,
                        this.fluids,
                        this.chemicals,
                        this.chance,
                        this.want,
                        this.returns,
                        pinned,
                        this.others
                );
    }

    public CraftStep withOthers(List<String> others) {
        return new CraftStep(
                this.recipeId,
                this.typeId,
                this.output,
                this.outputCount,
                this.crafts,
                this.inputs,
                this.machineId,
                this.fluids,
                this.chemicals,
                this.chance,
                this.want,
                this.returns,
                this.pinned,
                others
        );
    }

    public boolean allows(@Nullable String machine) {
        return machine != null && !this.pinned && this.others.contains(machine);
    }

    public boolean returnsItem(StackKey item) {
        for (CraftStep.Ing ing : this.returns) {
            if (ing.item().equals(item)) {
                return true;
            }
        }

        return false;
    }

    public boolean chancy() {
        return this.chance < 1.0F;
    }

    public long promised() {
        if (this.chancy()) {
            return this.want;
        }

        long outputCount = Math.max(1, this.outputCount);
        long promised = this.crafts * outputCount;
        return this.crafts > 0L && promised / outputCount != this.crafts ? 2305843009213693951L : promised;
    }

    public long expected(long crafts) {
        if (crafts <= 0L) {
            return 0L;
        } else {
            return !this.chancy()
                    ? crafts * Math.max(1, this.outputCount)
                    : (long) Math.floor((double) crafts * Math.max(1, this.outputCount) * this.chance + 1.0E-6);
        }
    }

    public long runsFor(long requestedOutput) {
        int seeds = this.seedCount();
        int outputCount = seeds > 0 ? Math.max(1, this.outputCount - seeds) : this.outputCount;
        return SccRecipe.runsFor(requestedOutput, outputCount, this.chance);
    }

    public boolean seeds(CraftStep.Ing input) {
        return input != null
                && input.consumed()
                && input.count() > 0
                && input.item().equals(this.output)
                && this.outputCount > input.count();
    }

    public int seedCount() {
        int seeds = 0;

        for (CraftStep.Ing input : this.inputs) {
            if (this.seeds(input)) {
                seeds += input.count();
            }
        }

        return seeds < this.outputCount ? seeds : 0;
    }

    public long stockFor(CraftStep.Ing input, long crafts) {
        if (this.seeds(input)) {
            return input.count();
        } else {
            long count = Math.max(0, input.count());
            if (count != 0L && crafts > 0L) {
                long stock = count * crafts;
                return stock / count != crafts ? 2305843009213693951L : stock;
            } else {
                return 0L;
            }
        }
    }

    public boolean isAe2() {
        return isExternal(this.typeId);
    }

    public boolean isRs() {
        return RS.equals(this.typeId);
    }

    public static boolean isExternal(@Nullable ResourceLocation typeId) {
        return AE2.equals(typeId) || RS.equals(typeId);
    }

    public static boolean inWorld(@Nullable ResourceLocation typeId) {
        return typeId != null && IN_WORLD.contains(typeId.toString());
    }

    public boolean isCrafting() {
        return "minecraft".equals(this.typeId.getNamespace()) && "crafting".equals(this.typeId.getPath());
    }

    public String encode() {
        StringBuilder encoded = new StringBuilder(96);
        encoded.append(this.recipeId)
                .append('|')
                .append(this.typeId)
                .append('|')
                .append(this.output.encode())
                .append('|')
                .append(this.outputCount)
                .append('|')
                .append(this.crafts)
                .append('|');
        boolean first = true;

        for (CraftStep.Ing input : this.inputs) {
            if (!first) {
                encoded.append(';');
            }

            first = false;
            encoded.append(input.consumed() ? input.count() : -input.count()).append(',').append(input.item().encode());
        }

        boolean chancy = this.chancy();
        boolean hasOthers = !this.others.isEmpty();
        boolean hasExtras = !this.returns.isEmpty() || hasOthers;
        if (this.machineId != null && !this.machineId.isEmpty() || !this.fluids.isEmpty() || !this.chemicals.isEmpty() || chancy || hasExtras) {
            encoded.append('|')
                    .append(this.pinned && this.machineId != null && !this.machineId.isEmpty() ? "=" : "")
                    .append(this.machineId == null ? "" : this.machineId);
        }

        if (!this.fluids.isEmpty() || !this.chemicals.isEmpty() || chancy || hasExtras) {
            encoded.append('|');
            boolean firstFluid = true;

            for (CraftStep.Fluid fluid : this.fluids) {
                if (!firstFluid) {
                    encoded.append(';');
                }

                firstFluid = false;
                encoded.append(fluid.optional() ? -fluid.amount() : fluid.amount()).append(',').append(BuiltInRegistries.FLUID.getKey(fluid.fluid()));
            }
        }

        if (!this.chemicals.isEmpty() || chancy || hasExtras) {
            encoded.append('|');
            boolean firstChem = true;

            for (CraftStep.Chem chem : this.chemicals) {
                if (!firstChem) {
                    encoded.append(';');
                }

                firstChem = false;
                encoded.append(chem.mbPerRun()).append(',').append(chem.id());
            }
        }

        if (chancy) {
            encoded.append('|').append(this.chance).append('|').append(this.want);
        } else if (hasExtras) {
            encoded.append("||");
        }

        if (hasExtras) {
            encoded.append('|');
            boolean firstReturn = true;

            for (CraftStep.Ing returned : this.returns) {
                if (!firstReturn) {
                    encoded.append(';');
                }

                firstReturn = false;
                encoded.append(returned.count()).append(',').append(returned.item().encode());
            }
        }

        if (hasOthers) {
            encoded.append('|').append(String.join(";", this.others));
        }

        return encoded.toString();
    }

    public static CraftStep decode(String encoded) {
        String[] parts = encoded.split("\\|", -1);
        if (parts.length < 6) {
            return null;
        }

        StackKey output = StackKey.decode(parts[2]);
        ResourceLocation typeId = ResourceLocation.tryParse(parts[1]);
        if (output != null && typeId != null) {
            int outputCount = parseInt(parts[3], 1);
            long crafts = parseLong(parts[4], 1L);
            List<CraftStep.Ing> inputs = new ArrayList<>();
            if (!parts[5].isEmpty()) {
                for (String token : parts[5].split(";")) {
                    String[] fields = token.split(",");
                    if (fields.length >= 2) {
                        int count = parseInt(fields[0], 1);
                        StackKey item = StackKey.decode(fields[1]);
                        if (item != null) {
                            inputs.add(new CraftStep.Ing(item, Math.max(1, Math.abs(count)), count >= 0));
                        }
                    }
                }
            }

            String machineId = parts.length > 6 ? parts[6] : "";
            boolean pinned = machineId.startsWith("=");
            if (pinned) {
                machineId = machineId.substring(1);
            }

            List<CraftStep.Fluid> fluids = new ArrayList<>();
            if (parts.length > 7 && !parts[7].isEmpty()) {
                for (String token : parts[7].split(";")) {
                    String[] fields = token.split(",");
                    if (fields.length >= 2) {
                        int amount = parseInt(fields[0], 0);
                        ResourceLocation fluidId = ResourceLocation.tryParse(fields[1]);
                        if (amount != 0 && fluidId != null && BuiltInRegistries.FLUID.containsKey(fluidId)) {
                            fluids.add(new CraftStep.Fluid(BuiltInRegistries.FLUID.get(fluidId), Math.abs(amount), amount < 0));
                        }
                    }
                }
            }

            List<CraftStep.Chem> chemicals = new ArrayList<>();
            if (parts.length > 8 && !parts[8].isEmpty()) {
                for (String token : parts[8].split(";")) {
                    String[] fields = token.split(",");
                    if (fields.length >= 2) {
                        long mbPerRun = parseLong(fields[0], 0L);
                        if (mbPerRun > 0L && ResourceLocation.tryParse(fields[1]) != null) {
                            chemicals.add(new CraftStep.Chem(fields[1], mbPerRun));
                        }
                    }
                }
            }

            if (inputs.isEmpty() && fluids.isEmpty() && chemicals.isEmpty() && !isExternal(typeId)) {
                return null;
            }

            float chance = 1.0F;
            long want = 0L;
            if (parts.length > 9 && !parts[9].isEmpty()) {
                try {
                    chance = Float.parseFloat(parts[9].trim());
                } catch (NumberFormatException ignored) {
                    chance = 1.0F;
                }

                if (parts.length > 10) {
                    want = parseLong(parts[10], 0L);
                }
            }

            List<CraftStep.Ing> returns = new ArrayList<>();
            if (parts.length > 11 && !parts[11].isEmpty()) {
                for (String token : parts[11].split(";")) {
                    String[] fields = token.split(",", 2);
                    if (fields.length >= 2) {
                        int count = parseInt(fields[0], 0);
                        StackKey item = StackKey.decode(fields[1]);
                        if (count > 0 && item != null) {
                            returns.add(new CraftStep.Ing(item, count, true));
                        }
                    }
                }
            }

            List<String> others = new ArrayList<>();
            if (parts.length > 12 && !parts[12].isEmpty()) {
                for (String token : parts[12].split(";")) {
                    if (!token.isBlank() && ResourceLocation.tryParse(token) != null) {
                        others.add(token);
                    }
                }
            }

            return new CraftStep(
                    parts[0],
                    typeId,
                    output,
                    Math.max(1, outputCount),
                    Math.max(1L, crafts),
                    inputs,
                    machineId,
                    List.copyOf(fluids),
                    List.copyOf(chemicals),
                    chance,
                    want,
                    returns,
                    pinned && !machineId.isEmpty(),
                    others
            );
        } else {
            return null;
        }
    }

    private static int parseInt(String value, int fallback) {
        try {
            return Integer.parseInt(value.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static long parseLong(String value, long fallback) {
        try {
            return Long.parseLong(value.trim());
        } catch (Exception ignored) {
            return fallback;
        }
    }

    public record Chem(String id, long mbPerRun) {
    }

    public record Fluid(net.minecraft.world.level.material.Fluid fluid, int amount, boolean optional) {
        public Fluid(net.minecraft.world.level.material.Fluid fluid, int amount) {
            this(fluid, amount, false);
        }
    }

    public record Ing(StackKey item, int count, boolean consumed) {
    }
}
