package fnn.dnstnotb.client.whisper.audio;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import javax.sound.sampled.Mixer.Info;

public class MicStreamRecorder implements AutoCloseable {
   public static final int SAMPLE_RATE = 16000;
   private static final int FRAME_MS = 20;
   private static final int FRAME_SAMPLES = 320;
   private static final int FRAME_BYTES = 640;
   private final AudioFormat format = new AudioFormat(16000.0F, 16, 1, true, true);
   private TargetDataLine line;
   /** debug: which device was really opened */
   public volatile String openedDevice = "?";
   /** debug: non-empty if we had to fall back */
   public volatile String openWarning = "";

   public static List<String> listInputDevices() {
      List<String> out = new ArrayList<>();

      for (Info mi : AudioSystem.getMixerInfo()) {
         Mixer mixer = AudioSystem.getMixer(mi);
         if (mixer.getTargetLineInfo().length > 0) {
            String name = safe(mi.getName());
            String desc = safe(mi.getDescription());
            out.add(name + " | " + desc);
         }
      }

      return out;
   }

   public void open(String nameFilter) throws LineUnavailableException {
      if (this.line == null) {
         javax.sound.sampled.DataLine.Info lineInfo = new javax.sound.sampled.DataLine.Info(TargetDataLine.class, this.format);
         String nf = nameFilter == null ? "" : nameFilter.trim().toLowerCase();
         if (nf.isEmpty()) {
            this.line = (TargetDataLine)AudioSystem.getLine(lineInfo);
            this.line.open(this.format);
            this.line.start();
            this.openedDevice = "system default";
         } else {
            for (Info mi : AudioSystem.getMixerInfo()) {
               String name = safe(mi.getName()).toLowerCase();
               String desc = safe(mi.getDescription()).toLowerCase();
               if (name.contains(nf) || desc.contains(nf)) {
                  Mixer mixer = AudioSystem.getMixer(mi);
                  if (mixer.isLineSupported(lineInfo)) {
                     TargetDataLine candidate = (TargetDataLine)mixer.getLine(lineInfo);
                     candidate.open(this.format);
                     candidate.start();
                     this.line = candidate;
                     this.openedDevice = safe(mi.getName()) + " (" + safe(mi.getDescription()) + ")";
                     return;
                  }
               }
            }

            // patched: previously this opened the default mic and THEN threw, which made the transcriber quit.
            TargetDataLine fallback = (TargetDataLine)AudioSystem.getLine(lineInfo);
            fallback.open(this.format);
            fallback.start();
            this.line = fallback;
            this.openedDevice = "system default (no match for '" + nameFilter + "')";
            this.openWarning = "No microphone matched '" + nameFilter + "' - using the system default mic instead";
         }
      }
   }

   public float[] readFrame() {
      if (this.line == null) {
         throw new IllegalStateException("Mic not opened");
      } else {
         byte[] buf = new byte[640];
         int off = 0;

         while (off < buf.length) {
            int r = this.line.read(buf, off, buf.length - off);
            if (r > 0) {
               off += r;
            } else {
               // patched: avoid a 100% CPU spin when the device stalls / is closed
               if (!this.line.isOpen()) {
                  throw new IllegalStateException("Mic line closed");
               }
               try {
                  Thread.sleep(5L);
               } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException("interrupted");
               }
            }
         }

         return this.pcm16beToFloat(buf);
      }
   }

   private float[] pcm16beToFloat(byte[] audioBytes) {
      ByteBuffer bb = ByteBuffer.wrap(audioBytes).order(ByteOrder.BIG_ENDIAN);
      float[] out = new float[audioBytes.length / 2];

      for (int i = 0; i < out.length; i++) {
         short s = bb.getShort();
         out[i] = s / 32768.0F;
      }

      return out;
   }

   private static String safe(String s) {
      return s == null ? "" : s;
   }

   @Override
   public void close() {
      if (this.line != null) {
         try {
            this.line.stop();
         } catch (Exception var3) {
         }

         try {
            this.line.close();
         } catch (Exception var2) {
         }

         this.line = null;
      }
   }
}
