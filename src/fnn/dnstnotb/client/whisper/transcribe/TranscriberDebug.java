package fnn.dnstnotb.client.whisper.transcribe;

import fnn.dnstnotb.client.DnstNotbClient;
import fnn.dnstnotb.client.whisper.model.ModelManager;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.class_2561;
import net.minecraft.class_310;

/** Live debug info for the transcriber: action-bar HUD + chat events. Settings: dnstnotb-debug.properties */
public final class TranscriberDebug {
   private static final String S = "\u00a7";
   private static final int BAR_CELLS = 12;

   public volatile double threshold = 0.012;
   public volatile boolean hud = true;
   public volatile boolean chat = true;

   public volatile String state = "starting";
   public volatile String micDevice = "?";
   public volatile double rms;
   public volatile double peak;
   public volatile long frames;
   public volatile long lastFrameNanos;
   public volatile int heard;
   public volatile int empty;
   public volatile int blips;
   public volatile long lastMs;
   public volatile double lastAudioSec;

   private ModelManager modelManager;
   private String lang = "?";
   private final long startNanos = System.nanoTime();
   private final ArrayDeque<String> pending = new ArrayDeque<>();
   private final Path file;
   private long fileStamp = -1L;
   private int tick;
   private ScheduledExecutorService exec;

   public TranscriberDebug() {
      Path p;
      try {
         p = Path.of(FabricLoader.getInstance().getGameDir().toString(), "dnstnotb-debug.properties");
      } catch (Throwable t) {
         p = Path.of("dnstnotb-debug.properties");
      }
      this.file = p;
   }

   // ---------- lifecycle ----------
   public void begin(ModelManager mm, String lang) {
      this.modelManager = mm;
      this.lang = lang == null ? "?" : lang;
      this.reloadIfChanged();
      this.say(S + "b[dnstnotb] " + S + "fdebug on " + S + "8(edit " + S + "7dnstnotb-debug.properties" + S + "8)");
      this.say(" " + S + "7model " + S + "f" + this.modelLabel() + S + "7  lang " + S + "f" + this.lang
         + S + "7  threshold " + S + "f" + fmt3(this.threshold));
      String sys = this.activeFlags();
      if (!sys.isEmpty()) {
         this.say(" " + S + "7build flags " + S + "f" + sys);
      }
      this.exec = Executors.newSingleThreadScheduledExecutor(r -> {
         Thread t = new Thread(r, "dnstnotb-debug-hud");
         t.setDaemon(true);
         return t;
      });
      this.exec.scheduleWithFixedDelay(this::safeTick, 500L, 200L, TimeUnit.MILLISECONDS);
   }

   public void end() {
      this.state = "stopped";
      ScheduledExecutorService e = this.exec;
      if (e != null) {
         e.shutdownNow();
      }
   }

   // ---------- events from the transcriber ----------
   public void onMicOpened(String device, String warning) {
      this.micDevice = device;
      this.say(" " + S + "7mic " + S + "f" + device);
      if (warning != null && !warning.isEmpty()) {
         this.say(" " + S + "c" + warning);
      }
   }

   public void onMicFailed(String why) {
      this.state = "MIC FAILED";
      this.say(S + "c[dnstnotb] microphone failed: " + why);
   }

   public void onFrame(double r) {
      this.rms = r;
      this.peak = Math.max(r, this.peak * 0.985);
      this.frames++;
      this.lastFrameNanos = System.nanoTime();
   }

   public void onBlip() {
      this.blips++;
   }

   public void onDecoded(String text, long ms, double audioSec, int blocks) {
      this.lastMs = ms;
      this.lastAudioSec = audioSec;
      DnstNotbClient.LOGGER.info("[debug] decode " + ms + " ms for " + fmt2(audioSec) + " s audio -> '" + text + "'");
      if (text == null || text.isEmpty()) {
         this.empty++;
         return;
      }
      this.heard++;
      if (this.chat) {
         String verdict = blocks > 0 ? S + "a" + blocks + " block match" : S + "7no block name";
         this.say(S + "b[dnstnotb] " + S + "fheard: " + S + "e\"" + text + "\" " + S + "8| " + verdict
            + S + "8| " + S + "7" + ms + " ms (" + fmt2(this.rtf()) + "x)");
      }
   }

   public void say(String msg) {
      synchronized (this.pending) {
         if (this.pending.size() > 40) {
            this.pending.pollFirst();
         }
         this.pending.addLast(msg);
      }
   }

   // ---------- HUD ----------
   private void safeTick() {
      try {
         this.tick();
      } catch (Throwable ignored) {
      }
   }

   private void tick() {
      this.tick++;
      if (this.tick % 5 == 1) {
         this.reloadIfChanged();
      }
      class_310 mc = class_310.method_1551();
      if (mc == null || mc.field_1724 == null) {
         return;
      }
      List<String> msgs;
      synchronized (this.pending) {
         msgs = new ArrayList<>(this.pending);
         this.pending.clear();
      }
      String bar = this.hud ? this.line() : null;
      if (msgs.isEmpty() && bar == null) {
         return;
      }
      final List<String> m = msgs;
      final String b = bar;
      mc.execute(() -> {
         net.minecraft.class_746 p = mc.field_1724;
         if (p == null) {
            return;
         }
         for (String s : m) {
            p.method_7353(class_2561.method_43470(s), false);
         }
         if (b != null) {
            p.method_7353(class_2561.method_43470(b), true);
         }
      });
   }

   private String line() {
      boolean pageA = (this.tick / 10) % 2 == 0;
      if (pageA) {
         return S + "7MIC " + S + "8[" + this.bar() + S + "8] " + S + "f" + fmt3(this.peak) + S + "8/" + S + "7" + fmt3(this.threshold)
            + " " + this.stateColored();
      }
      return S + "7" + this.modelLabel() + S + "8 | " + S + "7dec " + S + "f" + this.lastMs + S + "7ms " + S + "8| " + S + "7x"
         + S + "f" + fmt2(this.rtf()) + S + "8 | " + S + "7heard " + S + "f" + this.heard + S + "8/" + S + "7" + this.empty;
   }

   private String bar() {
      double max = this.threshold * 3.0;
      int filled = (int)Math.round(Math.min(1.0, this.peak / max) * BAR_CELLS);
      int thrCell = BAR_CELLS / 3;
      StringBuilder sb = new StringBuilder();
      for (int i = 0; i < BAR_CELLS; i++) {
         if (i < filled) {
            sb.append(i >= thrCell ? S + "a" : S + "7").append('|');
         } else {
            sb.append(S).append(i == thrCell ? "e" : "8").append(i == thrCell ? ':' : '.');
         }
      }
      return sb.toString();
   }

   private String stateColored() {
      String s = this.state;
      long now = System.nanoTime();
      if (!"DECODING".equals(s) && !"stopped".equals(s) && !"MIC FAILED".equals(s)) {
         if (this.frames == 0L && now - this.startNanos > 3_000_000_000L) {
            return S + "cNO AUDIO";
         }
         if (this.frames > 0L && now - this.lastFrameNanos > 2_000_000_000L) {
            return S + "cMIC STALLED";
         }
      }
      switch (s) {
         case "HEARING":
            return S + "eHEARING";
         case "DECODING":
            return S + "bDECODING";
         case "NO MODEL":
         case "MIC FAILED":
            return S + "c" + s;
         case "idle":
            return S + "7idle";
         default:
            return S + "7" + s;
      }
   }

   // ---------- helpers ----------
   private double rtf() {
      return this.lastAudioSec <= 0.0 ? 0.0 : (this.lastMs / 1000.0) / this.lastAudioSec;
   }

   private String modelLabel() {
      String n = this.modelManager == null ? "?" : this.modelManager.getModelName();
      if (n == null) {
         return "?";
      }
      if (n.startsWith("ggml-")) {
         n = n.substring(5);
      }
      if (n.endsWith(".bin")) {
         n = n.substring(0, n.length() - 4);
      }
      return n;
   }

   private String activeFlags() {
      try {
         String info = this.modelManager == null ? "" : this.modelManager.getSystemInfo();
         if (info == null || info.isEmpty()) {
            return "";
         }
         StringBuilder sb = new StringBuilder();
         for (String part : info.split("\\|")) {
            String[] kv = part.trim().split("=");
            if (kv.length == 2 && kv[1].trim().equals("1")) {
               sb.append(kv[0].trim()).append(' ');
            }
         }
         return sb.toString().trim();
      } catch (Throwable t) {
         return "";
      }
   }

   private static String fmt3(double v) {
      return String.format(Locale.ROOT, "%.3f", v);
   }

   private static String fmt2(double v) {
      return String.format(Locale.ROOT, "%.2f", v);
   }

   // ---------- settings file ----------
   private void reloadIfChanged() {
      try {
         if (!Files.exists(this.file)) {
            Files.writeString(this.file,
               "# dnstnotb debug settings (reloaded automatically while the game runs)\n"
                  + "# hud = live action-bar line (mic level / state / model / timing)\n"
                  + "# chat = chat line for every heard phrase\n"
                  + "# threshold = mic level (RMS) that counts as speech; lower it if the bar never reaches the marker\n"
                  + "hud=true\nchat=true\nthreshold=0.012\n");
         }
         long m = Files.getLastModifiedTime(this.file).toMillis();
         if (m == this.fileStamp) {
            return;
         }
         this.fileStamp = m;
         Properties p = new Properties();
         try (Reader r = Files.newBufferedReader(this.file)) {
            p.load(r);
         }
         this.hud = Boolean.parseBoolean(p.getProperty("hud", "true").trim());
         this.chat = Boolean.parseBoolean(p.getProperty("chat", "true").trim());
         double t = Double.parseDouble(p.getProperty("threshold", "0.012").trim());
         this.threshold = Math.max(0.0005, Math.min(0.5, t));
      } catch (Throwable ignored) {
      }
   }
}
