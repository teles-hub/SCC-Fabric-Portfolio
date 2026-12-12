package de.scc.calculator.client;

import de.scc.calculator.SccLog;
import de.scc.calculator.calc.RecipeBook;
import de.scc.calculator.client.screen.CraftSim;
import de.scc.calculator.client.screen.NetworkReportScreen;
import de.scc.calculator.network.payload.DoctorPayload;

import java.util.ArrayList;
import java.util.List;

/**
 * Opens a diagnostic report sent by the server. The original also appended
 * Just Dire Things goo diagnostics; that mod is not part of the target.
 */
public final class SccDoctor {
    private SccDoctor() { }

    public static void show(DoctorPayload payload) {
        List<String> lines = new ArrayList<>();
        String body = payload.body();
        if (!body.isEmpty()) {
            for (String line : body.split("\n")) lines.add(line);
        }
        if (!DoctorPayload.NETWORK_REPORT.equals(payload.title())) {
            NetworkReportScreen.open(payload.title(), lines);
            return;
        }

        RecipeBook book = null;
        try {
            book = AnalysisManager.get().book();
        } catch (Throwable ignored) {
        }
        lines.addAll(CraftSim.diagnose(book));
        SccLog.info("doctor", "---- report, client side ----");
        for (String line : lines) SccLog.info("doctor", line.replace('\t', ' '));
        NetworkReportScreen.open(DoctorPayload.NETWORK_REPORT, lines);
    }
}
