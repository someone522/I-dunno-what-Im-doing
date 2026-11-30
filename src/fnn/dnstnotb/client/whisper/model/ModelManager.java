package fnn.dnstnotb.client.whisper.model;

import fnn.dnstnotb.client.DnstNotbClient;
import io.github.givimad.whisperjni.WhisperContext;
import io.github.givimad.whisperjni.WhisperJNI;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public class ModelManager {
   private static ModelManager instance;
   private static final Path MODEL_DIR = Path.of(".dnstnotb-models");
   private static final Path MODEL_DIR_PATH = Path.of(FabricLoader.getInstance().getGameDir().toString(), MODEL_DIR.toString());
   private WhisperJNI whisper;
   private WhisperContext context;
   private volatile String modelName = "?";
   private volatile String systemInfo = "";

   private ModelManager() {
      this.loadWhisperLibrary();
      this.ensureDirExists();
   }

   public static ModelManager getInstance() {
      if (instance == null) {
         instance = new ModelManager();
      }

      return instance;
   }

   private void loadWhisperLibrary() {
      try {
         WhisperJNI.loadLibrary();
         this.whisper = new WhisperJNI();
      } catch (IOException var2) {
         DnstNotbClient.LOGGER.error("Failed to load Whisper JNI", var2);
         this.whisper = null;
      }
   }

   private void ensureDirExists() {
      try {
         if (Files.notExists(MODEL_DIR_PATH)) {
            Files.createDirectory(MODEL_DIR_PATH);
         }
      } catch (IOException var2) {
         throw new RuntimeException("Failed to create model dir: " + MODEL_DIR_PATH, var2);
      }
   }

   public void loadModel(String modelName) {
      if (this.whisper == null) {
         DnstNotbClient.LOGGER.error("Whisper JNI not loaded, cannot load model.");
         this.context = null;
      } else {
         if (this.context != null) {
            try {
               this.context.close();
            } catch (Exception var5) {
            }
         }

         this.context = null;
         Path modelPath = MODEL_DIR_PATH.resolve(modelName);

         try {
            this.context = this.whisper.init(modelPath);
            DnstNotbClient.LOGGER.info("Whisper model loaded: {}", modelName);
            this.modelName = modelName;
            this.readSystemInfo();
         } catch (IOException var4) {
            DnstNotbClient.LOGGER.error("Model not found / failed to init: {}", modelPath, var4);
            this.context = null;
         }
      }
   }

   public String getModelName() {
      return this.modelName;
   }

   public String getSystemInfo() {
      return this.systemInfo;
   }

   private void readSystemInfo() {
      try {
         java.lang.reflect.Method m = WhisperJNI.class.getDeclaredMethod("printSystemInfo");
         m.setAccessible(true);
         Object r = m.invoke(this.whisper);
         this.systemInfo = r == null ? "" : r.toString();
         DnstNotbClient.LOGGER.info("[debug] whisper system info: " + this.systemInfo);
      } catch (Throwable t) {
         this.systemInfo = "";
      }
   }

   public boolean isReady() {
      return this.whisper != null && this.context != null;
   }

   public WhisperModel getModel() {
      if (!this.isReady()) {
         throw new IllegalStateException("Whisper not ready");
      } else {
         return new WhisperModel(this.whisper, this.context);
      }
   }
}
