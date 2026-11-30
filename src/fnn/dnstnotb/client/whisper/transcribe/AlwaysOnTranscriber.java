package fnn.dnstnotb.client.whisper.transcribe;

import fnn.dnstnotb.client.DnstNotbClient;
import fnn.dnstnotb.client.whisper.audio.MicStreamRecorder;
import fnn.dnstnotb.client.whisper.model.ModelManager;
import io.github.givimad.whisperjni.WhisperFullParams;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sound.sampled.LineUnavailableException;

public class AlwaysOnTranscriber {
   private final ModelManager modelManager;
   private final String micNameFilter;
   private final String whisperLang;
   private final TranscriberDebug dbg = new TranscriberDebug();
   private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
      Thread t = new Thread(r, "dnstnotb-whisper-transcriber");
      t.setDaemon(true);
      return t;
   });
   private volatile boolean running = false;
   private volatile MicStreamRecorder activeMic = null;
   private volatile Future<?> task = null;
   private static final int START_SPEECH_FRAMES = 3;
   private static final int END_SILENCE_FRAMES = 15;
   private static final int MIN_SPEECH_FRAMES = 10;
   private static final int MAX_PHRASE_SECONDS = 8;
   private static final int FRAMES_PER_SECOND = 50;
   private static final int MAX_PHRASE_FRAMES = 400;

   public AlwaysOnTranscriber(ModelManager modelManager, String micNameFilter, String whisperLang) {
      this.modelManager = modelManager;
      this.micNameFilter = micNameFilter == null ? "" : micNameFilter;
      this.whisperLang = whisperLang;
   }

   public synchronized void start() {
      if (!this.running) {
         this.running = true;
         this.task = this.executor.submit(() -> {
            DnstNotbClient.LOGGER.info("Always-on transcriber started. micFilter='{}', lang='{}'", this.micNameFilter, this.whisperLang);
            this.dbg.begin(this.modelManager, this.whisperLang);

            try {
               List<String> devs = MicStreamRecorder.listInputDevices();
               if (!devs.isEmpty()) {
                  DnstNotbClient.LOGGER.info("Input devices:");

                  for (String d : devs) {
                     DnstNotbClient.LOGGER.info(" - {}", d);
                  }
               } else {
                  DnstNotbClient.LOGGER.info("No input devices found (AudioSystem).");
               }
            } catch (Throwable var33) {
            }

            try (MicStreamRecorder mic = new MicStreamRecorder()) {
               this.activeMic = mic;

               try {
                  mic.open(this.micNameFilter);
                  this.dbg.onMicOpened(mic.openedDevice, mic.openWarning);
                  DnstNotbClient.LOGGER.info("[debug] microphone opened: " + mic.openedDevice);
               } catch (LineUnavailableException var29) {
                  DnstNotbClient.LOGGER.error("Failed to open microphone", var29);
                  this.dbg.onMicFailed(String.valueOf(var29.getMessage()));
                  return;
               }

               WhisperFullParams params = new WhisperFullParams();
               params.language = this.whisperLang;
               params.translate = false;
               boolean inSpeech = false;
               int speechStartConfirm = 0;
               int silenceFrames = 0;
               List<float[]> frames = new ArrayList<>();
               this.dbg.state = "idle";

               while (this.running && !Thread.currentThread().isInterrupted()) {
                  if (!this.modelManager.isReady()) {
                     this.dbg.state = "NO MODEL";
                     sleepInterruptible(250L);
                  } else {
                     float[] frame;
                     try {
                        frame = mic.readFrame();
                     } catch (Throwable var27) {
                        if (!this.running) {
                           return;
                        }

                        DnstNotbClient.LOGGER.error("Mic read error", var27);
                        sleepInterruptible(100L);
                        continue;
                     }

                     double rms = rms(frame);
                     this.dbg.onFrame(rms);
                     boolean speechNow = rms >= this.dbg.threshold;
                     if (!inSpeech) {
                        this.dbg.state = "idle";
                        if (speechNow) {
                           speechStartConfirm++;
                           frames.add(frame);
                           if (speechStartConfirm >= START_SPEECH_FRAMES) {
                              inSpeech = true;
                              silenceFrames = 0;
                           }
                        } else {
                           speechStartConfirm = 0;
                           frames.clear();
                        }
                     } else {
                        this.dbg.state = "HEARING";
                        frames.add(frame);
                        if (speechNow) {
                           silenceFrames = 0;
                        } else {
                           silenceFrames++;
                        }

                        boolean phraseTooLong = frames.size() >= MAX_PHRASE_FRAMES;
                        boolean phraseEnded = silenceFrames >= END_SILENCE_FRAMES;
                        if (phraseEnded || phraseTooLong) {
                           int speechFrames = frames.size() - silenceFrames;
                           if (speechFrames >= MIN_SPEECH_FRAMES) {
                              List<float[]> speechOnly = frames.subList(0, Math.max(0, speechFrames));
                              float[] audio = flatten(speechOnly);
                              double audioSec = audio.length / 16000.0;
                              audio = padToAtLeastOneSecond(audio);

                              try {
                                 this.dbg.state = "DECODING";
                                 long t0 = System.nanoTime();
                                 String text = this.modelManager.getModel().transcribe(audio, params);
                                 long ms = (System.nanoTime() - t0) / 1_000_000L;
                                 text = text == null ? "" : text.trim();
                                 int blocks = 0;
                                 if (!text.isEmpty()) {
                                    try {
                                       blocks = DnstNotbClient.findBlocksInText(text).size();
                                    } catch (Throwable ignored) {
                                    }
                                 }
                                 this.dbg.onDecoded(text, ms, audioSec, blocks);
                                 if (!text.isEmpty()) {
                                    DnstNotbClient.sendTranscribed(text);
                                 }
                              } catch (Throwable var28) {
                                 if (this.running) {
                                    DnstNotbClient.LOGGER.error("Transcription error", var28);
                                    this.dbg.say("\u00a7c[dnstnotb] transcription error: " + var28);
                                 }
                              }
                           } else {
                              this.dbg.onBlip();
                           }

                           inSpeech = false;
                           speechStartConfirm = 0;
                           silenceFrames = 0;
                           frames.clear();
                           this.dbg.state = "idle";
                        }
                     }
                  }
               }
            } catch (Throwable var31) {
               if (this.running) {
                  DnstNotbClient.LOGGER.error("AlwaysOnTranscriber crashed", var31);
                  this.dbg.say("\u00a7c[dnstnotb] transcriber crashed: " + var31);
               }
            } finally {
               this.activeMic = null;
               this.running = false;
               this.dbg.end();
               DnstNotbClient.LOGGER.info("Always-on transcriber stopped.");
            }
         });
      }
   }

   public synchronized void stop() {
      if (this.running) {
         this.running = false;
         Future<?> f = this.task;
         if (f != null) {
            f.cancel(true);
         }

         MicStreamRecorder mic = this.activeMic;
         if (mic != null) {
            try {
               mic.close();
            } catch (Throwable var4) {
            }
         }
      }
   }

   public boolean isRunning() {
      return this.running;
   }

   private static float[] padToAtLeastOneSecond(float[] audio) {
      int minSamples = 19200;
      if (audio.length >= minSamples) {
         return audio;
      } else {
         float[] padded = new float[minSamples];
         System.arraycopy(audio, 0, padded, 0, audio.length);
         return padded;
      }
   }

   private static double rms(float[] a) {
      double sum = 0.0;

      for (float v : a) {
         sum += (double)v * v;
      }

      return Math.sqrt(sum / Math.max(1, a.length));
   }

   private static float[] flatten(List<float[]> frames) {
      int total = 0;

      for (float[] f : frames) {
         total += f.length;
      }

      float[] out = new float[total];
      int off = 0;

      for (float[] f : frames) {
         System.arraycopy(f, 0, out, off, f.length);
         off += f.length;
      }

      return out;
   }

   private static void sleepInterruptible(long ms) {
      try {
         Thread.sleep(ms);
      } catch (InterruptedException var3) {
         Thread.currentThread().interrupt();
      }
   }
}
