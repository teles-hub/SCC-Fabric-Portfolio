package de.scc.calculator.network;

import de.scc.calculator.SccLog;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * SCC 1.6.5 text wire format: a length-prefixed UTF-8 string, deflated above
 * 512 bytes, with a hard 16 MiB ceiling.
 *
 * <p>Ported unchanged from the original; the vanilla {@link VarInt} and
 * {@link ByteBufCodecs} APIs exist on Fabric 1.21.1. Oversized text is cut at
 * the last line break (or code point) instead of dropping the connection.</p>
 */
public final class SccWire {
   private static final int PLAIN_UP_TO = 512;
   public static final int MAX_BYTES = 16777216;
   private static final int LOG_FROM = 262144;
   public static final int STOCK_CHARS = 4000000;
   private static final int PLAIN = 0;
   private static final int DEFLATE = 1;
   public static final StreamCodec<ByteBuf, String> TEXT = StreamCodec.of(SccWire::write, SccWire::read);

   private SccWire() {
   }

   public static StreamCodec<ByteBuf, String> capped(int max, String what) {
      StreamCodec<ByteBuf, String> utf = ByteBufCodecs.stringUtf8(max);
      return StreamCodec.of((buffer, value) -> utf.encode(buffer, fit(value, max, what)), utf::decode);
   }

   public static String fit(String value, int max, String what) {
      if (value == null) {
         return "";
      }

      if (value.length() <= max) {
         return value;
      }

      SccLog.warn("wire", what + ": " + value.length() + " characters do not fit into " + max + " - sent empty instead of dropping the connection");
      return "";
   }

   public static void write(ByteBuf buffer, String value) {
      byte[] bytes = bytes(value);
      if (bytes.length <= PLAIN_UP_TO) {
         VarInt.write(buffer, PLAIN);
         VarInt.write(buffer, bytes.length);
         buffer.writeBytes(bytes);
      } else {
         byte[] packed = deflate(bytes);
         if (bytes.length >= LOG_FROM) {
            SccLog.info("wire", "long text: " + bytes.length + " bytes, packed " + packed.length);
         }

         VarInt.write(buffer, DEFLATE);
         VarInt.write(buffer, bytes.length);
         VarInt.write(buffer, packed.length);
         buffer.writeBytes(packed);
      }
   }

   public static String read(ByteBuf buffer) {
      int format = VarInt.read(buffer);
      int length = VarInt.read(buffer);
      if (length < 0 || length > MAX_BYTES) {
         throw new DecoderException("SCC text too long: " + length + " bytes (max " + MAX_BYTES + ")");
      }

      if (format == PLAIN) {
         if (buffer.readableBytes() < length) {
            throw new DecoderException("SCC text cut off");
         }

         byte[] plain = new byte[length];
         buffer.readBytes(plain);
         return new String(plain, StandardCharsets.UTF_8);
      } else if (format != DEFLATE) {
         throw new DecoderException("SCC text in unknown format " + format);
      } else {
         int packedLength = VarInt.read(buffer);
         if (packedLength >= 0 && packedLength <= buffer.readableBytes()) {
            byte[] packed = new byte[packedLength];
            buffer.readBytes(packed);
            return new String(inflate(packed, length), StandardCharsets.UTF_8);
         } else {
            throw new DecoderException("SCC text cut off");
         }
      }
   }

   private static byte[] bytes(String value) {
      byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
      if (bytes.length <= MAX_BYTES) {
         return bytes;
      }

      int cut = MAX_BYTES;

      while (cut > 0 && bytes[cut - 1] != 10) {
         cut--;
      }

      if (cut == 0) {
         cut = MAX_BYTES;

         while (cut > 0 && (bytes[cut] & 192) == 128) {
            cut--;
         }
      }

      SccLog.warn("wire", "text of " + bytes.length + " bytes is too big to send, cut to " + cut + " bytes");
      return Arrays.copyOf(bytes, cut);
   }

   private static byte[] deflate(byte[] value) {
      Deflater deflater = new Deflater(1);

      try {
         deflater.setInput(value);
         deflater.finish();
         ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, value.length / 4));
         byte[] chunk = new byte[65536];

         while (!deflater.finished()) {
            int written = deflater.deflate(chunk);
            out.write(chunk, 0, written);
         }

         return out.toByteArray();
      } finally {
         deflater.end();
      }
   }

   private static byte[] inflate(byte[] packed, int length) {
      Inflater inflater = new Inflater();

      try {
         inflater.setInput(packed);
         byte[] out = new byte[length];
         int written = 0;

         while (written < length) {
            int produced = inflater.inflate(out, written, length - written);
            if (produced == 0 && (inflater.finished() || inflater.needsInput() || inflater.needsDictionary())) {
               break;
            }

            written += produced;
         }

         if (written != length) {
            throw new DecoderException("SCC text broken: " + written + " of " + length + " bytes");
         } else {
            return out;
         }
      } catch (DataFormatException broken) {
         throw new DecoderException("SCC text broken", broken);
      } finally {
         inflater.end();
      }
   }
}
