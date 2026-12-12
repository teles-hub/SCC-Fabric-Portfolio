package de.scc.calculator.client.screen;

import de.scc.calculator.SccConfig;
import de.scc.calculator.client.SccSoundGate;
import de.scc.calculator.registry.SccSounds;
import org.jetbrains.annotations.Nullable;

/** Faithful port of the original job feedback sounds (500 ms throttle, config volume). */
public final class JobSounds {
   private static final long GAP_MS = 500L;
   private static long last;

   private JobSounds() {
   }

   public static void ended(boolean done, @Nullable String reason) {
      SccConfig config = SccConfig.get();
      if (config.jobSound) {
         if (done || !"cancelled".equals(reason)) {
            float volume = Math.max(0.0F, Math.min(1.0F, config.jobSoundVolume));
            if (!(volume <= 0.0F)) {
               long now = System.currentTimeMillis();
               if (now - last >= GAP_MS) {
                  last = now;
                  SccSoundGate.ui(done ? SccSounds.JOB_DONE : SccSounds.JOB_STUCK, volume, 1.0F);
               }
            }
         }
      }
   }
}
