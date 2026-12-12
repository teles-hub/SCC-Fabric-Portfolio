package de.scc.calculator.network.payload;

import de.scc.calculator.SuperCoolCalculator;
import de.scc.calculator.network.SccWire;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Diagnostic report shown by {@code SccDoctor}; same title/body contract as the original. */
public record DoctorPayload(String title, String body) implements CustomPacketPayload {
    public static final String NETWORK_REPORT = "scc.gui.report.network.title";
    public static final Type<DoctorPayload> TYPE = new Type<>(SuperCoolCalculator.id("doctor"));
    public static final StreamCodec<RegistryFriendlyByteBuf, DoctorPayload> STREAM_CODEC =
            StreamCodec.composite(
                    SccWire.capped(256, "report title"), DoctorPayload::title,
                    SccWire.TEXT, DoctorPayload::body,
                    DoctorPayload::new);

    public DoctorPayload {
        title = title == null ? "" : title;
        body = body == null ? "" : body;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
