package de.scc.calculator.client.screen;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;

public final class SccIcons {
   public static final int SIZE = 12;
   private static final Map<String, String[]> ART = new HashMap<>();

   private SccIcons() {
   }

   public static boolean has(String var0) {
      return var0 != null && ART.containsKey(var0);
   }

   private static int colour(char var0) {
      boolean var1 = SccTheme.isLight();

      return switch (var0) {
         case '#' -> var1 ? -14709824 : -10499592;
         default -> 0;
         case '*', 'p' -> -30080;
         case '+' -> var1 ? -7678475 : -3870977;
         case '-' -> var1 ? -15770494 : -13858636;
         case ':', 'n' -> var1 ? -7563610 : -9734777;
         case 'B' -> -9747168;
         case 'G' -> -4689396;
         case 'K' -> -14452173;
         case 'R' -> -8515563;
         case 'S' -> -10787466;
         case 'U' -> -14725208;
         case 'V' -> -8770640;
         case '^', 'y' -> -1834;
         case 'b' -> -5736898;
         case 'g' -> -14802;
         case 'k' -> -10695830;
         case 'o' -> var1 ? -14996934 : -16381682;
         case 'r' -> -2087893;
         case 's' -> -2695962;
         case 't' -> -6774093;
         case 'u' -> -11887120;
         case 'v' -> -3118081;
         case 'w' -> -1;
      };
   }

   private static int grey(int var0, float var1, int var2) {
      int var3 = var0 >> 16 & 0xFF;
      int var4 = var0 >> 8 & 0xFF;
      int var5 = var0 & 0xFF;
      int var6 = (var3 * 30 + var4 * 59 + var5 * 11) / 100;
      int var7 = var2 >> 16 & 0xFF;
      int var8 = var2 >> 8 & 0xFF;
      int var9 = var2 & 0xFF;
      int var10 = (int)(var6 + (var7 - var6) * var1);
      int var11 = (int)(var6 + (var8 - var6) * var1);
      int var12 = (int)(var6 + (var9 - var6) * var1);
      return var0 & 0xFF000000 | var10 << 16 | var11 << 8 | var12;
   }

   public static void draw(GuiGraphics var0, String var1, int var2, int var3, int var4, int var5, SccIcons.Look var6) {
      String[] var7 = ART.get(var1);
      if (var7 != null) {
         int var8 = var2 + (var4 - var7[0].length()) / 2;
         int var9 = var3 + (var5 - var7.length) / 2;
         SccGui.begin();

         for (int var10 = 0; var10 < var7.length; var10++) {
            String var11 = var7[var10];

            for (int var12 = 0; var12 < var11.length(); var12++) {
               char var13 = var11.charAt(var12);
               int var14 = colour(var13);
               if (var14 != 0) {
                  if (var6 == SccIcons.Look.DISABLED) {
                     if (var13 == 'o') {
                        continue;
                     }

                     var14 = SccGui.GLYPH_OFF;
                  } else if (var6 == SccIcons.Look.DIM && var13 != 'o') {
                     var14 = grey(var14, 0.45F, SccTheme.isLight() ? -1643792 : -14011579);
                  }

                  SccGui.rect(var0, var8 + var12, var9 + var10, var8 + var12 + 1, var9 + var10 + 1, var14);
               }
            }
         }

         SccGui.end(var0);
      }
   }

   public static Set<String> names() {
      return Collections.unmodifiableSet(ART.keySet());
   }

   private static void put(String var0, String... var1) {
      ART.put(var0, var1);
   }

   static {
      put(
         "rs_ignore",
         "............",
         "............",
         "............",
         ".......oo...",
         "..oo..orRo..",
         ".orRoorpRro.",
         "orpRroorRo..",
         ".orRooooo...",
         "..ooorRro...",
         "..orrpRRro..",
         "...orRRro...",
         "....oooo...."
      );
      put(
         "rs_high",
         "............",
         ".*...**...*.",
         "..*.oooo.*..",
         "...oppppo...",
         "...oprrpo...",
         "...oRrrRo...",
         "....oBbo....",
         "....oBbo....",
         "....oBbo....",
         "....oBbo....",
         "....oBbo....",
         ".....oo....."
      );
      put(
         "rs_low",
         "............",
         "............",
         "....oooo....",
         "...oRRRRo...",
         "...oRSSRo...",
         "...oRRRRo...",
         "....oBbo....",
         "....oBbo....",
         "....oBbo....",
         "....oBbo....",
         "....oBbo....",
         ".....oo....."
      );
      put(
         "dir_in",
         ".....oo.....",
         "....o+#o....",
         "....o+#o....",
         "...oo+#oo...",
         "..o+####-o..",
         ".o.o+##-o.o.",
         "oto.o##o.oto",
         "oto..oo..oto",
         "otooooooooto",
         "osssssssssso",
         "otttttttttto",
         ".oooooooooo."
      );
      put(
         "dir_out",
         ".....oo.....",
         "....o##o....",
         "...o+##-o...",
         "..o+####-o..",
         ".o.oo+#oo.o.",
         "oto.o+#o.oto",
         "oto.o+#o.oto",
         "oto.o+#o.oto",
         "otooooooooto",
         "osssssssssso",
         "otttttttttto",
         ".oooooooooo."
      );
      put(
         "dir_both",
         "...o....o...",
         "..o#o..o#o..",
         "..o#o.o###o.",
         ".oo#oo#####o",
         "o#####oo#oo.",
         ".o###o.o#oo.",
         "oto#o..o#oto",
         "otoo....ooto",
         "otooooooooto",
         "osssssssssso",
         "otttttttttto",
         ".oooooooooo."
      );
      put(
         "list_white",
         ".oooooooooo.",
         "owwwwwwwwwwo",
         "owwwwwwwKwwo",
         "owwwwwwKKwwo",
         "owKwwwKKwwwo",
         "owKKwKKwwwwo",
         "owwKKKwwwwwo",
         "owwwKwwwwwwo",
         "owwwwwwwwwwo",
         "owttttttwwwo",
         "owwwwwwwwwwo",
         ".oooooooooo."
      );
      put(
         "list_black",
         ".oooooooooo.",
         "oSSSSSSSSSSo",
         "oSrSSSSSSrSo",
         "oSSrSSSSrSSo",
         "oSSSrSSrSSSo",
         "oSSSSrrSSSSo",
         "oSSSSrrSSSSo",
         "oSSSrSSrSSSo",
         "oSSrSSSSrSSo",
         "oSrSSSSSSrSo",
         "oSSSSSSSSSSo",
         ".oooooooooo."
      );
      put(
         "craft",
         ".oooooooo...",
         "osssssssso..",
         "osttttttSo..",
         "oSSSSSSSSo..",
         ".ooobBooo...",
         "...obBo.oo..",
         "...obBooggo.",
         "...obBoggggo",
         "...obBoggggo",
         "...obBooggo.",
         "....oo..oo..",
         "............"
      );
      put(
         "energy",
         "......ooo...",
         ".....oyygo..",
         "....oyggo...",
         "...oyggoo...",
         "..oygggggo..",
         "...oogggo...",
         "...oggGo....",
         "..oggGo.....",
         ".ogGGo......",
         ".oGoo.......",
         "..o.........",
         "............"
      );
      put(
         "keep_tool",
         "..ooooo.....",
         ".ossssso....",
         "osoooooso...",
         ".o..oBooso..",
         "...oBooosoo.",
         "..oBoo#####o",
         ".oBo.o#+##-o",
         "oBo..o#+##-o",
         ".o...o#+##-o",
         "......o##-o.",
         ".......o#o..",
         "........o..."
      );
      put(
         "void",
         "....oooo....",
         "..oovvvvoo..",
         ".ovvVVVVvvo.",
         ".ovVVooVVvo.",
         "ovVVooooVVvo",
         "ovVoooooVVvo",
         "ovVVoooooVvo",
         "ovVVooooVVvo",
         ".ovVVooVVvo.",
         ".ovvVVVVvvo.",
         "..oovvvvoo..",
         "....oooo...."
      );
      put(
         "lock",
         "....oooo....",
         "...otttto...",
         "..otooooto..",
         "..oto..oto..",
         "..otooooto..",
         ".oggggggggo.",
         ".ogyyyyyygo.",
         ".ogGGooGGgo.",
         ".ogGGooGGgo.",
         ".ogGGGGGGgo.",
         ".oGGGGGGGGo.",
         "..oooooooo.."
      );
      put(
         "lock_open",
         "......oooo..",
         ".....otttto.",
         "....otooooto",
         "....oto..oto",
         ".ooootooo.o.",
         "oggggggggo..",
         "ogyyyyyygo..",
         "ogGGooGGgo..",
         "ogGGooGGgo..",
         "ogGGGGGGgo..",
         "oGGGGGGGGo..",
         ".oooooooo..."
      );
      put(
         "lock_result",
         "......oo....",
         "...ooouuo...",
         "..otttuUuo..",
         ".otooouUuo..",
         ".otoooouo...",
         "oggggggggo..",
         "ogyyyyyygo..",
         "ogGGooGGgo..",
         "ogGGooGGgo..",
         "ogGGGGGGgo..",
         "oGGGGGGGGo..",
         ".oooooooo..."
      );
      put(
         "lock_empty",
         ".....oooooo.",
         "...ootttttto",
         "..ottttoooto",
         ".otoootoooto",
         ".otoootttto.",
         "oggggggggo..",
         "ogyyyyyygo..",
         "ogGGooGGgo..",
         "ogGGooGGgo..",
         "ogGGGGGGgo..",
         "oGGGGGGGGo..",
         ".oooooooo..."
      );
      put(
         "lock_signal",
         "...oooo.....",
         "..otttto.oo.",
         ".otooootoppo",
         ".oto..otprro",
         ".otooootoRRo",
         "oggggggggoo.",
         "ogyyyyyygo..",
         "ogGGooGGgo..",
         "ogGGooGGgo..",
         "ogGGGGGGgo..",
         "oGGGGGGGGo..",
         ".oooooooo..."
      );
      put(
         "bucket",
         ".oooooooooo.",
         "osssssssssso",
         "otuuuuuuuuto",
         "otUuuuuuuUto",
         ".osttttttSo.",
         ".osttttttSo.",
         ".osttttttSo.",
         "..osttttSo..",
         "..osttttSo..",
         "..ossSSSSo..",
         "...oooooo...",
         "............"
      );
      put(
         "unlock",
         ".oo......oo.",
         "orro....orro",
         "orrro..orrro",
         ".orrroorrro.",
         "..orrrrrro..",
         "...orRRro...",
         "...orRRro...",
         "..orrrrrro..",
         ".orrroorrro.",
         "orrro..orrro",
         "orro....orro",
         ".oo......oo."
      );
      put(
         "drain",
         ".oooooooooo.",
         "otttttttttto",
         "otuuuuuuuuto",
         "otuuuuuuuuto",
         "otttt##tttto",
         ".oooo##oooo.",
         "...oo##oo...",
         "..o######o..",
         "...o####o...",
         "....o##o....",
         ".....oo.....",
         "............"
      );
      put("plus", "........", "...##...", "...##...", ".######.", ".######.", "...##...", "...##...", "........");
      put("minus", "........", ".######.", ".######.", "........");
      put("equal", "........", ".######.", ".######.", "........", ".######.", ".######.", "........");
      put("zero", "........", "..####..", ".##..##.", ".##..##.", ".##..##.", ".##..##.", "..####..", "........");
      put("arrow_left", "..........", "....#.....", "...##.....", "..#######.", ".########.", "..#######.", "...##.....", "....#.....", "..........");
      put("arrow_right", "..........", ".....#....", ".....##...", ".#######..", ".########.", ".#######..", ".....##...", ".....#....", "..........");
      put(
         "close",
         ".oo......oo.",
         "otto....otto",
         "ottto..ottto",
         ".otttoottto.",
         "..otttttto..",
         "...otttto...",
         "...otttto...",
         "..otttttto..",
         ".otttoottto.",
         "ottto..ottto",
         "otto....otto",
         ".oo......oo."
      );
      put(
         "check",
         ".........oo.",
         "........okko",
         ".......okkKo",
         ".oo...okkKo.",
         "okko.okkKo..",
         "okkKokkKo...",
         ".okkkkKo....",
         "..okkKo.....",
         "...oKo......",
         "....o......."
      );
      put(
         "copy",
         ".oooooo.....",
         "osssssso....",
         "osssssso....",
         "ossoooooooo.",
         "ossowwwwwwo.",
         "ossowttttwo.",
         "ossowwwwwwo.",
         "ossowttttwo.",
         ".ooowwwwwwo.",
         "...owttwwwo.",
         "...oooooooo.",
         "............"
      );
      put(
         "warning",
         ".....oo.....",
         "....oggo....",
         "....ogGo....",
         "...oggGGo...",
         "...ogooGo...",
         "..oggoGGGo..",
         "..oggoGGGo..",
         ".ogggGGGGGo.",
         ".ogggoGGGGo.",
         "ogggggGGGGGo",
         "oGGGGGGGGGGo",
         ".oooooooooo."
      );
      put(
         "cycle",
         "....oooo.o..",
         "..oo####o#o.",
         ".o##oooo##o.",
         ".o#o..o###o.",
         "o#o....ooo..",
         "o#o.......o.",
         ".o.......o#o",
         "..ooo....o#o",
         ".o###o..o#o.",
         ".o##oooo##o.",
         ".o#o####oo..",
         "..o.oooo...."
      );
      put(
         "tree_expand",
         ".ooooooooo.",
         "ossssssssso",
         "osSSSSSSSso",
         "osSSSwSSSso",
         "osSSSwSSSso",
         "osSwwwwwSso",
         "osSSSwSSSso",
         "osSSSwSSSso",
         "osSSSSSSSso",
         "ossssssssso",
         ".ooooooooo."
      );
      put(
         "tree_collapse",
         ".ooooooooo.",
         "ossssssssso",
         "osSSSSSSSso",
         "osSSSSSSSso",
         "osSSSSSSSso",
         "osSwwwwwSso",
         "osSSSSSSSso",
         "osSSSSSSSso",
         "osSSSSSSSso",
         "ossssssssso",
         ".ooooooooo."
      );
      put(
         "chart",
         ".........oo.",
         "........o##o",
         "......ooo##o",
         ".....o##o##o",
         "...ooo##o##o",
         "..o##o##o##o",
         "..o##o##o##o",
         "..o##o##o##o",
         "..o##o##o##o",
         ".oooooooooo.",
         "otttttttttto",
         ".oooooooooo."
      );
      put(
         "search",
         "...oooo.....",
         "..otttto....",
         ".ot+##-to...",
         "ot+####-to..",
         "ot######to..",
         "ot-####-to..",
         ".ot-##-to...",
         "..otttttBo..",
         "...ooooBBbo.",
         ".......oBBbo",
         "........oBbo",
         ".........oo."
      );
      put(
         "chest",
         ".oooooooooo.",
         "obbbbbbbbbbo",
         "obBBBBBBBBbo",
         "obbbbbbbbbbo",
         "oBBBBggBBBBo",
         "obbbbGgbbbbo",
         "obBBBBBBBBbo",
         "obbbbbbbbbbo",
         "oBBBBBBBBBBo",
         ".oooooooooo."
      );
      put(
         "link",
         "............",
         "..oooo......",
         ".osssso.....",
         "osoooosooo..",
         "oso..otttto.",
         "oso.ostoooto",
         "osooosto.oto",
         ".osssso..oto",
         "..oootooooto",
         ".....otttto.",
         "......oooo..",
         "............"
      );
      put(
         "unlink",
         "..ooo.......",
         ".ossso......",
         "osoooso.o...",
         "oso.osoopo..",
         "osooosopo...",
         ".ossso.ooo..",
         "..ooo.ottto.",
         "..opootoooto",
         ".opo.otoooto",
         "..o...ottto.",
         ".......ooo..",
         "............"
      );
      put("eye", "....oooo....", "..oowwwwoo..", ".owwwuuwwwo.", "owwwuoouwwwo", "owwwuoouwwwo", ".owwwuuwwwo.", "..oowwwwoo..", "....oooo....");
      put(
         "place",
         ".....oo.....",
         "....o+#o....",
         "...oo+#oo...",
         "..o+####-o..",
         "...o+##-o...",
         "....o##o....",
         ".oooooooooo.",
         "okkkkkkkkkko",
         "obKkbbbKkbbo",
         "obbbBbbbbBbo",
         "oBbbbbBbbbBo",
         ".oooooooooo."
      );
      put(
         "drop",
         ".....oo.....",
         "....o+#o....",
         "...oo+#oo...",
         "..o+####-o..",
         "...o+##-o...",
         "....o##o....",
         "....ooooo...",
         "...oyyyyyo..",
         "..oygggggGo.",
         ".oygggggGGo.",
         "oGGGGGGGGo..",
         ".oooooooo..."
      );
      put(
         "order_first",
         "............",
         ".oo..oo..oo.",
         "oggoottootto",
         "oggoottootto",
         ".oo..ooo.oo.",
         "......o#o...",
         ".oooooo##o..",
         "o#########o.",
         ".oooooo##o..",
         "......o#o...",
         ".......o....",
         "............"
      );
      put(
         "order_random",
         "..ooooooo..",
         ".owwwwwwwo.",
         "owwwwwwwwso",
         "owwowwwowso",
         "owwwwwwwwso",
         "owwwwowwwso",
         "owwwwwwwwso",
         "owwowwwowso",
         "owwwwwwwwso",
         ".ossssssso.",
         "..ooooooo.."
      );
      put(
         "at_least",
         ".oo.......",
         "o##oo.....",
         ".oo##oo...",
         "...oo##oo.",
         ".....oo##o",
         "...oo##oo.",
         ".oo##oo...",
         "o##oo.....",
         ".oooooooo.",
         "o########o",
         ".oooooooo."
      );
      put(
         "at_most",
         ".......oo.",
         ".....oo##o",
         "...oo##oo.",
         ".oo##oo...",
         "o##oo.....",
         ".oo##oo...",
         "...oo##oo.",
         ".....oo##o",
         ".oooooooo.",
         "o########o",
         ".oooooooo."
      );
      put(
         "pour",
         ".oo.........",
         "ossoo.......",
         "ostssoo.....",
         ".osttsso....",
         "..ostttsoo..",
         "...ostttsuo.",
         "....ossuuuo.",
         ".....ooouo..",
         ".......ouo..",
         ".....oouUuo.",
         "....ouuuuuuo",
         ".....oooooo."
      );
      put(
         "battery",
         "....oo....",
         "..oottoo..",
         ".otttttto.",
         ".otkkkkto.",
         ".otkkkkto.",
         ".otkyykto.",
         ".otkkkkto.",
         ".otkkkkto.",
         ".otKKKKto.",
         ".otttttto.",
         "..oooooo.."
      );
      put("xp", "...oooo...", "..okkkko..", ".okyykkko.", "okywykkkKo", "okyykkkkKo", "okkkkkkKKo", "okkkkkKKKo", ".okkKKKKo.", "..oKKKKo..", "...oooo...");
      put(
         "quest",
         ".ooooooooo.",
         "oBBBBBBBBwo",
         "oBbbbbbbBwo",
         "oBbbbgbbBwo",
         "oBbbgggbBwo",
         "oBbbbgbbBwo",
         "oBbbbbbbBwo",
         "oBbbbbbbBwo",
         "oBBBBBBBBwo",
         ".ooooooooo."
      );
      put("magnet", ".oo....oo.", "osso..osso", "osso..osso", "orro..orro", "orro..orro", "orro..orro", "orrroorrro", ".orrrrrRo.", "..oRRRRo..", "...oooo...");
      put(
         "heart",
         "..ooo..ooo..",
         ".orrro.orRo.",
         "orwrrrorrrRo",
         "orwrrrrrrrRo",
         "orrrrrrrrrRo",
         ".orrrrrrrRo.",
         "..orrrrrRo..",
         "...orrrRo...",
         "....orRo....",
         ".....oo....."
      );
      put(
         "food",
         ".....ooo....",
         "....obbbo...",
         "...obbbbbo..",
         "..obbbbbbBo.",
         "..obbbbbbBo.",
         "..obbbbbBBo.",
         "...obbBBBo..",
         "...owBBBo...",
         ".oowwooo....",
         "owowo.......",
         "owwo........",
         ".oo........."
      );
      put(
         "reverse_order",
         "..oo....oo..",
         ".o##o..o--o.",
         "o####o.o--o.",
         ".o##oo.o--o.",
         ".o##o..o--o.",
         ".o##o..o--o.",
         ".o##o..o--o.",
         ".o##o..o--o.",
         ".o##o.oo--o.",
         ".o##o.o----o",
         ".o##o..o--o.",
         "..oo....oo.."
      );
      put(
         "clock",
         "....oooo....",
         "..ooggggoo..",
         ".oggyyyyGGo.",
         ".ogyyyoyyGo.",
         "ogyyyyoyyyGo",
         "ogyyyyooooGo",
         "ogyyyyyyyyGo",
         "ogyyyyyyyyGo",
         ".oGyyyyyyGo.",
         ".oGGyyyyGGo.",
         "..ooGGGGoo..",
         "....oooo...."
      );
      put(
         "fuel",
         ".....o....",
         "....oro...",
         "...orro...",
         "...orgro..",
         "..orggro..",
         ".orrgygro.",
         ".orgyyyro.",
         "orrgyyygro",
         "orggyyygro",
         ".orgyyyro.",
         "..orrrro..",
         "...oooo..."
      );
      put(
         "wand",
         "............",
         "........^...",
         ".......^^^..",
         "......oo^...",
         ".....owwo...",
         "....owwSo...",
         "...oSSoo....",
         "..oSSo......",
         ".oSSo.......",
         "oSSo........",
         ".oo.........",
         "............"
      );
      put(
         "sides_none",
         "...oooooo...",
         "..otttttto..",
         ".otooooooto.",
         "oto....oroto",
         "oto...orooto",
         "oto..oro.oto",
         "oto.oro..oto",
         "otooro...oto",
         "otoro....oto",
         ".otooooooto.",
         "..otttttto..",
         "...oooooo..."
      );
      put(
         "pattern",
         ".ooooooooo.",
         "owwwwwwwwwo",
         "ow#w#w#wwwo",
         "owwwwwwwwwo",
         "ow#w#w#w+wo",
         "owwwwwww+wo",
         "ow#w#w#wwwo",
         "owwwwwwwwwo",
         "owttttttwwo",
         "owwwwwwwwwo",
         ".ooooooooo."
      );
      put("play", ".oo.......", "okkoo.....", "okkkkoo...", "okkkkkkoo.", "okkkkkkkko", "okkkkkkKKo", "okkkkKKoo.", "okkKKoo...", "oKKoo.....", ".oo.......");
      put("pause", ".ooo.ooo.", "oggo.oggo", "oggo.oggo", "oggo.oggo", "oggo.oggo", "oggo.oggo", "oGGo.oGGo", "oGGo.oGGo", ".ooo.ooo.");
      put("stop", ".ooooooo.", "orrrrrrro", "orrrrrrro", "orrrrrrro", "orrrrrrRo", "orrrrrRRo", "orrrrRRRo", "oRRRRRRRo", ".ooooooo.");
      put(
         "trash",
         "....oo....",
         ".ooottooo.",
         "osssssssso",
         ".otttttto.",
         ".otSttSto.",
         ".otSttSto.",
         ".otSttSto.",
         ".otSttSto.",
         ".otSttSto.",
         "..otttto..",
         "...oooo..."
      );
      put("add", "...o...", "..oko..", ".ookoo.", "okkkkko", ".ooKoo.", "..oKo..", "...o...");
      put(
         "flag",
         ".oooooooo..",
         "osgggggggo.",
         "osgyyyggGo.",
         "osggyggGGo.",
         "osgggggGGo.",
         "osGGGGGGGo.",
         "osooooooo..",
         "oso........",
         "oso........",
         "oSo........",
         ".o........."
      );
      put(
         "sound",
         ".....o......",
         "....oso.*...",
         ".ooosso..*..",
         "ossss*.*..*.",
         "osttso.*..*.",
         "osttso.*..*.",
         "ossss*.*..*.",
         ".ooosso..*..",
         "....oso.*...",
         ".....o......"
      );
      put(
         "sound_off",
         ".....o......",
         "....oso.....",
         ".ooosso.....",
         "ossss*.r...r",
         "osttso..r.r.",
         "osttso...r..",
         "ossss*..r.r.",
         ".ooossor...r",
         "....oso.....",
         ".....o......"
      );
      put(
         "matter",
         ".....oo.....",
         "....orro....",
         "...orppro...",
         "..orppprro..",
         ".orpprrrRro.",
         "orpprrrrRRro",
         ".orprrrRRro.",
         "..orrrRRro..",
         "...orRRro...",
         "....oRRo....",
         ".....oo.....",
         "............"
      );
      put(
         "photon",
         "............",
         ".....^^.....",
         "..^.oooo.^..",
         "...oggggo...",
         "..ogyyyygo..",
         ".^ogyyyyGo^.",
         ".^ogyyygGo^.",
         "..ogyyggGo..",
         "...ogGGGo...",
         "..^.oooo.^..",
         ".....^^.....",
         "............"
      );
      put(
         "rename",
         ".........oo.",
         "........opRo",
         ".......opRRo",
         "......ogyRo.",
         ".....ogyGo..",
         "....ogyGo...",
         "...ogyGo....",
         "..ogyGo.....",
         ".ossGo......",
         ".oSso.......",
         "oSoo........",
         ".o.........."
      );
      put(
         "sort_near",
         "....oooo....",
         "...o####o...",
         "..o#++++#o..",
         ".o#+#gg#+#o.",
         ".o#+gyyg+#o.",
         ".o#+#gg#+#o.",
         "..o#+++-#o..",
         "...o#+-#o...",
         "....o#-o....",
         "....o-o.....",
         ".....o......"
      );
      put("sort_name", "..oo........", ".o##o.......", "o#oo#ooooo..", "o####oggggo.", "o#oo#ooogo..", "o#oo#oogoo..", ".o..ooggggo.", "......oooo..");
      put(
         "area",
         ".ooo....ooo.",
         "o###o..o###o",
         "o#oo....oo#o",
         "o#o..oo..o#o",
         ".o..oggo..o.",
         "...ogyygo...",
         "...ogyyGo...",
         ".o..ogGo..o.",
         "o#o..oo..o#o",
         "o#oo....oo#o",
         "o###o..o###o",
         ".ooo....ooo."
      );
      put(
         "beams",
         ".o...o...o..",
         "o#o.o#o.o#o.",
         ".o#oo#oo#o..",
         "..o#o#o#o...",
         ".ooogggooo..",
         "o###gyg###o.",
         ".ooogGgooo..",
         "..o#o#o#o...",
         ".o#oo#oo#o..",
         "o#o.o#o.o#o.",
         ".o...o...o.."
      );
   }

   public enum Look {
      NORMAL,
      DIM,
      DISABLED;
   }
}
