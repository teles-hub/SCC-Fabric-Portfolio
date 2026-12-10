package de.scc.calculator.client;

import java.util.function.Predicate;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;

public final class UiHooks {
   public static int hoverX = -1;
   public static int hoverY = -1;
   public static int gooTierPreview;
   public static boolean shiftHeld;
   public static volatile Predicate<Screen> placeholder = var0 -> false;

   private UiHooks() {
   }

   public static boolean isPlaceholder(@Nullable Screen var0) {
      return var0 != null && placeholder.test(var0);
   }
}
