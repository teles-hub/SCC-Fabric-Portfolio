package de.scc.calculator.client;

import de.scc.calculator.client.screen.LogicEditorScreen;
import de.scc.calculator.network.payload.LogicPayload;

/** Client-only entry point for logic editor snapshots (original {@code LogicPayload.handle}). */
public final class LogicEditorClient {
    private LogicEditorClient() {
    }

    public static void receive(LogicPayload payload) {
        LogicEditorScreen.receive(payload);
    }
}
