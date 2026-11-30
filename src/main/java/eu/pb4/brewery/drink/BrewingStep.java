package eu.pb4.brewery.drink;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

public enum BrewingStep {
    COOKING("cooking"),
    DISTILLATION("distillation"),
    AGING("aging");

    public static final Codec<BrewingStep> CODEC = Codec.STRING.comapFlatMap(value -> {
        for (var step : values()) {
            if (step.id.equals(value)) {
                return DataResult.success(step);
            }
        }
        return DataResult.error(() -> "Unknown brewing step: " + value);
    }, BrewingStep::id);

    private final String id;

    BrewingStep(String id) {
        this.id = id;
    }

    public String id() {
        return this.id;
    }
}
