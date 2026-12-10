package de.scc.calculator.network;

import de.scc.calculator.calc.BredTraits;
import de.scc.calculator.calc.SccRecipe;
import de.scc.calculator.calc.StackKey;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Custom Processing Calculator recipe, ported from SCC 1.6.5
 * {@code de.scc.calculator.network.CustomRecipe}.
 *
 * <p>The recipe model, limits, encoding and decoding are unchanged. This class
 * uses only vanilla and project types that already exist in the port, so no
 * source API needed replacing.</p>
 */
public record CustomRecipe(
        List<CustomRecipe.Out> outputs,
        List<CustomRecipe.In> inputs,
        List<CustomRecipe.FluidIn> fluids,
        boolean reversed,
        CustomRecipe.Options options
) {
    public static final int MAX_OUTPUTS = 4;
    public static final int MAX_INPUTS = 18;
    public static final int PAGE_INPUTS = 9;
    public static final int MAX_FLUIDS = 2;
    public static final int MAX_COUNT = 9999;
    public static final int MAX_MB = 1000000;
    public static final int MAX_WAVES = 4;
    public static final int MAX_SLOT = 255;
    public static final int RS_OUT_NONE = 0;
    public static final int RS_OUT_PULSE = 1;
    public static final int RS_OUT_HOLD = 2;
    public static final int RS_IN_IGNORE = 0;
    public static final int RS_IN_HIGH = 1;
    public static final int RS_IN_LOW = 2;

    public CustomRecipe {
        outputs = List.copyOf(outputs);
        inputs = List.copyOf(inputs);
        fluids = List.copyOf(fluids);
        if (options == null) {
            options = Options.NONE;
        }
    }

    public CustomRecipe(List<Out> outputs, List<In> inputs, List<FluidIn> fluids) {
        this(outputs, inputs, fluids, false, Options.NONE);
    }

    public CustomRecipe(List<Out> outputs, List<In> inputs, List<FluidIn> fluids, boolean reversed) {
        this(outputs, inputs, fluids, reversed, Options.NONE);
    }

    public CustomRecipe withReversed(boolean reversed) {
        return new CustomRecipe(this.outputs, this.inputs, this.fluids, reversed, this.options);
    }

    public CustomRecipe withOptions(Options options) {
        return new CustomRecipe(this.outputs, this.inputs, this.fluids, this.reversed, options);
    }

    public boolean usable() {
        return !outputs.isEmpty() && (!inputs.isEmpty() || !fluids.isEmpty());
    }

    @Nullable
    public Out main() {
        return outputs.isEmpty() ? null : outputs.get(0);
    }

    public String encode() {
        StringBuilder encoded = new StringBuilder();

        for (int index = 0; index < outputs.size(); index++) {
            if (index > 0) {
                encoded.append(';');
            }

            encoded.append(outputs.get(index).count()).append(',').append(outputs.get(index).item().encode());
        }

        encoded.append('|');

        for (int index = 0; index < inputs.size(); index++) {
            if (index > 0) {
                encoded.append(';');
            }

            In input = inputs.get(index);
            encoded.append(input.consumed() ? input.count() : -input.count()).append(',').append(input.item().encode());
        }

        encoded.append('|');

        for (int index = 0; index < fluids.size(); index++) {
            if (index > 0) {
                encoded.append(';');
            }

            encoded.append(fluids.get(index).amount()).append(',').append(fluids.get(index).fluid());
        }

        String optionsText = options.encode();
        if (reversed || !optionsText.isEmpty()) {
            encoded.append('|').append(reversed ? "r" : "");
        }

        if (!optionsText.isEmpty()) {
            encoded.append('|').append(optionsText);
        }

        return encoded.toString();
    }

    @Nullable
    public static CustomRecipe decode(@Nullable String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return null;
        }

        String[] fields = encoded.split("\\|", -1);
        if (fields.length < 2) {
            return null;
        }

        List<Out> decodedOutputs = new ArrayList<>();

        for (String part : list(fields[0])) {
            if (decodedOutputs.size() >= MAX_OUTPUTS) {
                break;
            }

            int comma = part.indexOf(',');
            if (comma > 0) {
                int count = parseInt(part.substring(0, comma));
                StackKey item = StackKey.decode(part.substring(comma + 1));
                if (item != null && count > 0) {
                    decodedOutputs.add(new Out(item, Math.min(SubstanceItem.is(item) ? MAX_MB : MAX_COUNT, count)));
                }
            }
        }

        List<In> decodedInputs = new ArrayList<>();
        List<Integer> inputIndices = new ArrayList<>();
        int inputIndex = -1;

        for (String part : list(fields[1])) {
            inputIndex++;
            if (decodedInputs.size() >= MAX_INPUTS) {
                break;
            }

            int comma = part.indexOf(',');
            if (comma > 0) {
                int count = parseInt(part.substring(0, comma));
                StackKey item = StackKey.decode(part.substring(comma + 1));
                if (item != null && count != 0) {
                    inputIndices.add(inputIndex);
                    decodedInputs.add(new In(item, Math.min(MAX_COUNT, Math.abs(count)), count > 0));
                }
            }
        }

        List<FluidIn> decodedFluids = new ArrayList<>();
        List<Integer> fluidIndices = new ArrayList<>();
        int fluidIndex = -1;
        if (fields.length > 2) {
            for (String part : list(fields[2])) {
                fluidIndex++;
                if (decodedFluids.size() >= MAX_FLUIDS) {
                    break;
                }

                int comma = part.indexOf(',');
                if (comma > 0) {
                    int amount = parseInt(part.substring(0, comma));
                    String fluid = part.substring(comma + 1);
                    if (amount > 0 && ResourceLocation.tryParse(fluid) != null) {
                        fluidIndices.add(fluidIndex);
                        decodedFluids.add(new FluidIn(fluid, Math.min(MAX_MB, amount)));
                    }
                }
            }
        }

        boolean reversed = fields.length > 3 && fields[3].contains("r");
        Options options = fields.length > 4
                ? Options.decode(fields[4], 72, 8).remap(inputIndices, fluidIndices)
                : Options.NONE;
        CustomRecipe recipe = new CustomRecipe(decodedOutputs, decodedInputs, decodedFluids, reversed, options);
        return recipe.usable() ? recipe : null;
    }

    private static List<String> list(String value) {
        return value != null && !value.isEmpty() ? List.of(value.split(";")) : List.of();
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    public SccRecipe toSccRecipe(ResourceLocation typeId, String id) {
        Out main = main();
        List<SccRecipe.Input> inputs = new ArrayList<>(this.inputs.size());
        List<SccRecipe.Fluid> fluids = new ArrayList<>(this.fluids.size());

        for (In input : this.inputs) {
            if (input.consumed() && SubstanceItem.is(input.item())) {
                Fluid fluid = SubstanceItem.fluidOf(input.item());
                if (fluid != null) {
                    fluids.add(new SccRecipe.Fluid(String.valueOf(BuiltInRegistries.FLUID.getKey(fluid)), input.count()));
                    continue;
                }

                if (SubstanceItem.chemicalOf(input.item()) != null) {
                    continue;
                }
            }

            StackKey key = planKey(input.item());
            boolean merged = false;
            int index = 0;

            while (true) {
                if (index < inputs.size()) {
                    SccRecipe.Input existing = inputs.get(index);
                    if (existing.consumed() != input.consumed() || !existing.options().get(0).equals(key)) {
                        index++;
                        continue;
                    }

                    inputs.set(index, new SccRecipe.Input(
                            existing.options(),
                            input.consumed() ? existing.count() + input.count() : Math.max(existing.count(), input.count()),
                            input.consumed()));
                    merged = true;
                }

                if (!merged) {
                    inputs.add(new SccRecipe.Input(List.of(key), input.count(), input.consumed()));
                }
                break;
            }
        }

        for (FluidIn fluid : this.fluids) {
            fluids.add(new SccRecipe.Fluid(fluid.fluid(), fluid.amount()));
        }

        return new SccRecipe(id, typeId, "Custom", main.item(), main.count(), inputs, fluids);
    }

    public Map<String, Long> chemicalNotes() {
        Map<String, Long> notes = new LinkedHashMap<>();

        for (In input : inputs) {
            if (input.consumed() && SubstanceItem.is(input.item()) && SubstanceItem.fluidOf(input.item()) == null) {
                String chemical = SubstanceItem.chemicalOf(input.item());
                if (chemical != null) {
                    notes.merge(chemical, (long) input.count(), Long::sum);
                }
            }
        }

        return notes;
    }

    public Map<String, Integer> substanceFluids() {
        Map<String, Integer> fluids = new LinkedHashMap<>();

        for (In input : inputs) {
            if (input.consumed() && SubstanceItem.is(input.item())) {
                Fluid fluid = SubstanceItem.fluidOf(input.item());
                if (fluid != null) {
                    fluids.merge(String.valueOf(BuiltInRegistries.FLUID.getKey(fluid)), input.count(), Integer::sum);
                }
            }
        }

        return fluids;
    }

    public static StackKey planKey(StackKey key) {
        return key != null && BredTraits.isBred(key) ? StackKey.of(key.item()) : key;
    }

    public static boolean substanceInput(In input) {
        return input.consumed() && SubstanceItem.is(input.item())
                && (SubstanceItem.fluidOf(input.item()) != null || SubstanceItem.chemicalOf(input.item()) != null);
    }

    public static boolean isCustomCategory(@Nullable ResourceLocation category) {
        return category != null && "scc".equals(category.getNamespace()) && category.getPath().startsWith("custom/");
    }

    public record FluidIn(String fluid, int amount) {
    }

    public record In(StackKey item, int count, boolean consumed) {
    }

    public record Options(
            List<CustomRecipe.Route> routes,
            List<Integer> fluidTargets,
            int waveDelay,
            boolean waitEmpty,
            int maxWait,
            int resultFrom,
            int redstoneOut,
            int redstoneIn,
            int energy,
            int batch,
            int priority,
            int cycle,
            String name,
            @Nullable StackKey icon
    ) {
        public static final int MAX_DELAY = 12000;
        public static final int MAX_MAXWAIT = 3600;
        public static final int MAX_ENERGY = 2000000000;
        public static final int MAX_BATCH = 64;
        public static final int MAX_PRIORITY = 9;
        public static final int MAX_NAME = 32;
        public static final Options NONE = new Options(
                List.of(), List.of(), 0, false, 0, 0, 0, 0, 0, 0, 0, 0, "", null);

        public Options {
            List<Route> normalizedRoutes = new ArrayList<>(routes == null ? List.of() : routes);

            for (int index = 0; index < normalizedRoutes.size(); index++) {
                if (normalizedRoutes.get(index) == null) {
                    normalizedRoutes.set(index, Route.DEFAULT);
                }
            }

            while (!normalizedRoutes.isEmpty() && normalizedRoutes.get(normalizedRoutes.size() - 1).isDefault()) {
                normalizedRoutes.remove(normalizedRoutes.size() - 1);
            }

            routes = List.copyOf(normalizedRoutes);
            List<Integer> normalizedTargets = new ArrayList<>(fluidTargets == null ? List.of() : fluidTargets);

            for (int index = 0; index < normalizedTargets.size(); index++) {
                Integer target = normalizedTargets.get(index);
                normalizedTargets.set(index, target == null ? 0 : Math.max(0, Math.min(16, target)));
            }

            while (!normalizedTargets.isEmpty() && normalizedTargets.get(normalizedTargets.size() - 1) == 0) {
                normalizedTargets.remove(normalizedTargets.size() - 1);
            }

            fluidTargets = List.copyOf(normalizedTargets);
            waveDelay = Math.max(0, Math.min(MAX_DELAY, waveDelay));
            maxWait = Math.max(0, Math.min(MAX_MAXWAIT, maxWait));
            resultFrom = Math.max(0, Math.min(16, resultFrom));
            redstoneOut = Math.max(0, Math.min(2, redstoneOut));
            redstoneIn = Math.max(0, Math.min(2, redstoneIn));
            energy = Math.max(0, Math.min(MAX_ENERGY, energy));
            batch = Math.max(0, Math.min(MAX_BATCH, batch));
            priority = Math.max(-9, Math.min(9, priority));
            cycle = Math.max(0, Math.min(MAX_DELAY, cycle));
            name = name == null ? "" : name.replaceAll("[\\t\\n\\r]", " ");
            if (name.length() > MAX_NAME) {
                name = name.substring(0, MAX_NAME);
            }
        }

        public Route route(int index) {
            return index >= 0 && index < routes.size() ? routes.get(index) : Route.DEFAULT;
        }

        public int fluidTarget(int index) {
            return index >= 0 && index < fluidTargets.size() ? fluidTargets.get(index) : 0;
        }

        public boolean waves() {
            for (Route route : routes) {
                if (route.wave() > 0) {
                    return true;
                }
            }

            return false;
        }

        public int lastWave() {
            int last = 0;

            for (Route route : routes) {
                last = Math.max(last, route.wave());
            }

            return last;
        }

        public boolean routed() {
            return !routes.isEmpty()
                    || !fluidTargets.isEmpty()
                    || resultFrom != 0
                    || redstoneOut != 0
                    || redstoneIn != 0
                    || energy != 0
                    || batch != 0
                    || cycle != 0
                    || waveDelay != 0
                    || waitEmpty;
        }

        public boolean isDefault() {
            return !routed() && priority == 0 && name.isEmpty() && icon == null && maxWait == 0;
        }

        Options remap(List<Integer> routeIndices, List<Integer> fluidIndices) {
            List<Route> remappedRoutes = new ArrayList<>(routeIndices.size());

            for (int index : routeIndices) {
                remappedRoutes.add(route(index));
            }

            List<Integer> remappedTargets = new ArrayList<>(fluidIndices.size());

            for (int index : fluidIndices) {
                remappedTargets.add(fluidTarget(index));
            }

            return new Options(
                    remappedRoutes,
                    remappedTargets,
                    waveDelay,
                    waitEmpty,
                    maxWait,
                    resultFrom,
                    redstoneOut,
                    redstoneIn,
                    energy,
                    batch,
                    priority,
                    cycle,
                    name,
                    icon
            );
        }

        public Options withRoutes(List<Route> routes) {
            return new Options(
                    routes,
                    fluidTargets,
                    waveDelay,
                    waitEmpty,
                    maxWait,
                    resultFrom,
                    redstoneOut,
                    redstoneIn,
                    energy,
                    batch,
                    priority,
                    cycle,
                    name,
                    icon
            );
        }

        public Options withFluidTargets(List<Integer> fluidTargets) {
            return new Options(
                    routes,
                    fluidTargets,
                    waveDelay,
                    waitEmpty,
                    maxWait,
                    resultFrom,
                    redstoneOut,
                    redstoneIn,
                    energy,
                    batch,
                    priority,
                    cycle,
                    name,
                    icon
            );
        }

        public String encode() {
            if (isDefault()) {
                return "";
            }

            StringBuilder encoded = new StringBuilder();
            if (!routes.isEmpty()) {
                StringBuilder routeText = new StringBuilder();

                for (int index = 0; index < routes.size(); index++) {
                    if (index > 0) {
                        routeText.append('/');
                    }

                    routeText.append(routes.get(index).encode());
                }

                put(encoded, "t", routeText.toString());
            }

            if (!fluidTargets.isEmpty()) {
                StringBuilder targetText = new StringBuilder();

                for (int index = 0; index < fluidTargets.size(); index++) {
                    if (index > 0) {
                        targetText.append('/');
                    }

                    targetText.append(fluidTargets.get(index));
                }

                put(encoded, "f", targetText.toString());
            }

            if (waveDelay != 0) {
                put(encoded, "d", String.valueOf(waveDelay));
            }

            if (waitEmpty) {
                put(encoded, "e", "1");
            }

            if (maxWait != 0) {
                put(encoded, "m", String.valueOf(maxWait));
            }

            if (resultFrom != 0) {
                put(encoded, "o", String.valueOf(resultFrom));
            }

            if (redstoneOut != 0) {
                put(encoded, "ro", String.valueOf(redstoneOut));
            }

            if (redstoneIn != 0) {
                put(encoded, "ri", String.valueOf(redstoneIn));
            }

            if (energy != 0) {
                put(encoded, "en", String.valueOf(energy));
            }

            if (batch != 0) {
                put(encoded, "b", String.valueOf(batch));
            }

            if (priority != 0) {
                put(encoded, "p", String.valueOf(priority));
            }

            if (cycle != 0) {
                put(encoded, "c", String.valueOf(cycle));
            }

            if (!name.isEmpty()) {
                put(encoded, "n", escape(name));
            }

            if (icon != null) {
                put(encoded, "i", escape(icon.encode()));
            }

            return encoded.toString();
        }

        private static void put(StringBuilder encoded, String key, String value) {
            if (encoded.length() > 0) {
                encoded.append(';');
            }

            encoded.append(key).append('=').append(value);
        }

        public static Options decode(@Nullable String encoded, int maxRoutes, int maxFluidTargets) {
            if (encoded == null || encoded.isBlank()) {
                return NONE;
            }

            List<Route> routes = new ArrayList<>();
            List<Integer> fluidTargets = new ArrayList<>();
            int waveDelay = 0;
            int maxWait = 0;
            int resultFrom = 0;
            int redstoneOut = 0;
            int redstoneIn = 0;
            int energy = 0;
            int batch = 0;
            int priority = 0;
            int cycle = 0;
            boolean waitEmpty = false;
            String name = "";
            StackKey icon = null;

            for (String entry : encoded.split(";")) {
                int separator = entry.indexOf('=');
                if (separator > 0) {
                    String key = entry.substring(0, separator);
                    String value = entry.substring(separator + 1);
                    switch (key) {
                        case "t":
                            for (String routeText : value.split("/")) {
                                if (routes.size() >= Math.min(maxRoutes, 18)) {
                                    break;
                                }

                                routes.add(Route.decode(routeText));
                            }
                            break;
                        case "f":
                            for (String targetText : value.split("/")) {
                                if (fluidTargets.size() >= Math.min(maxFluidTargets, 2)) {
                                    break;
                                }

                                fluidTargets.add(parseInt(targetText));
                            }
                            break;
                        case "d":
                            waveDelay = parseInt(value);
                            break;
                        case "e":
                            waitEmpty = "1".equals(value);
                            break;
                        case "m":
                            maxWait = parseInt(value);
                            break;
                        case "o":
                            resultFrom = parseInt(value);
                            break;
                        case "ro":
                            redstoneOut = parseInt(value);
                            break;
                        case "ri":
                            redstoneIn = parseInt(value);
                            break;
                        case "en":
                            energy = parseInt(value);
                            break;
                        case "b":
                            batch = parseInt(value);
                            break;
                        case "p":
                            priority = parseInt(value);
                            break;
                        case "c":
                            cycle = parseInt(value);
                            break;
                        case "n":
                            name = unescape(value);
                            break;
                        case "i":
                            icon = StackKey.decode(unescape(value));
                            break;
                    }
                }
            }

            return new Options(
                    routes, fluidTargets, waveDelay, waitEmpty, maxWait, resultFrom,
                    redstoneOut, redstoneIn, energy, batch, priority, cycle, name, icon);
        }

        private static String escape(String value) {
            return URLEncoder.encode(value, StandardCharsets.UTF_8);
        }

        private static String unescape(String value) {
            try {
                return URLDecoder.decode(value, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException invalid) {
                return "";
            }
        }
    }

    public record Out(StackKey item, int count) {
    }

    public record Route(int target, int slot, int wave) {
        public static final int MACHINE = 0;
        public static final int SPREAD = -1;
        public static final Route DEFAULT = new Route(0, -1, 0);

        public Route {
            target = target < -1 ? 0 : Math.min(target, 16);
            slot = Math.max(-1, Math.min(MAX_SLOT, slot));
            wave = Math.max(0, Math.min(MAX_WAVES - 1, wave));
        }

        public boolean isDefault() {
            return target == 0 && slot < 0 && wave == 0;
        }

        public Route withTarget(int target) {
            return new Route(target, slot, wave);
        }

        public Route withSlot(int slot) {
            return new Route(target, slot, wave);
        }

        public Route withWave(int wave) {
            return new Route(target, slot, wave);
        }

        String encode() {
            return (target == -1 ? "s" : String.valueOf(target)) + ":" + (slot < 0 ? "" : slot) + ":" + wave;
        }

        static Route decode(String encoded) {
            String[] parts = encoded.split(":", -1);
            int target = parts.length > 0 && "s".equals(parts[0]) ? -1 : (parts.length > 0 ? parseInt(parts[0]) : 0);
            int slot = parts.length > 1 && !parts[1].isEmpty() ? parseInt(parts[1]) : -1;
            int wave = parts.length > 2 ? parseInt(parts[2]) : 0;
            return new Route(target, slot, wave);
        }
    }
}
