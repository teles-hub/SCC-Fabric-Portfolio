package de.scc.calculator.client;

import de.scc.calculator.SccConfig;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Faithful port of the original autocraft notice policy (levels, chat gating
 * and strip visibility). Notices are suppressed while a {@link JobToast} shows
 * the same event, exactly like the original {@code AutocraftNotices}.
 */
public final class AutocraftNotices {
   public static final String ALL = "all";
   public static final String ERRORS = "errors";
   public static final String OFF = "off";
   public static final String[] LEVELS = new String[]{"all", "errors", "off"};
   private static final Set<String> CONFIRMATIONS = Set.of(
      "scc.msg.job.done", "scc.msg.job.started", "scc.msg.order.started", "scc.msg.craft.started", "scc.msg.requester.ordered"
   );
   private static final Set<String> FAILURES = Set.of("scc.msg.job.failed");

   private AutocraftNotices() {
   }

   public static String level() {
      return SccConfig.get().autocraftNotices;
   }

   public static void cycle() {
      SccConfig config = SccConfig.get();
      int index = 0;

      while (index < LEVELS.length && !LEVELS[index].equals(config.autocraftNotices)) {
         index++;
      }

      config.autocraftNotices = LEVELS[(index + 1) % LEVELS.length];
      SccConfig.save();
   }

   public static Component label(String level) {
      return Component.translatable("scc.settings.autocraftNotices." + level);
   }

   public static boolean allows(Component message) {
      if (message != null && message.getContents() instanceof TranslatableContents contents) {
         String key = contents.getKey();
         if (key.startsWith("scc.msg.storage.")) {
            return SccConfig.get().storageWarnings;
         } else {
            String level = level();
            if ("scc.msg.job.done".equals(key) && JobToast.wanted(false)) {
               return false;
            } else if ("scc.msg.job.failed".equals(key) && JobToast.wanted(true)) {
               return false;
            } else if (CONFIRMATIONS.contains(key)) {
               return ALL.equals(level);
            } else {
               return FAILURES.contains(key) ? !OFF.equals(level) : true;
            }
         }
      } else {
         return true;
      }
   }

   public static boolean strip(boolean errors) {
      String level = level();
      return OFF.equals(level) ? false : !ERRORS.equals(level) || errors;
   }
}
