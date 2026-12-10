package de.scc.calculator.client.guide;

import net.minecraft.client.Minecraft;

/**
 * Fabric port of the SCC 1.6.5 guide opener: opens {@link GuideScreen} on top
 * of the current screen, optionally jumping to a chapter/head anchor.
 */
public final class GuideOpener {
   private GuideOpener() {
   }

   public static void open() {
      Minecraft var0 = Minecraft.getInstance();
      var0.setScreen(new GuideScreen(var0.screen));
   }

   public static void open(String var0, String var1) {
      Minecraft var2 = Minecraft.getInstance();
      GuideScreen var3 = new GuideScreen(var2.screen);
      if (var0 != null && !var0.isEmpty()) {
         var3.at(var0, var1);
      }

      var2.setScreen(var3);
   }
}
