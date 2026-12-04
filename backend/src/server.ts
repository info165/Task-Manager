import { FfmpegAudioProcessor } from "./ai/audioProcessor";
import { createGeminiTaskService } from "./ai/geminiService";
import { createSpeechToTextService } from "./ai/speechService";
import { createApp } from "./app";
import { loadConfig } from "./config";
import { initFirebaseServices, verifyFirestoreDiagnostics } from "./firebase";
import { createWhatsAppProvider } from "./whatsapp/provider";
import { FunscholarWhatsAppService } from "./whatsapp/service";

async function main(): Promise<void> {
  const config = loadConfig(process.env);
  const firebase = initFirebaseServices(config);
  const provider = createWhatsAppProvider(config);
  const speechService = createSpeechToTextService(config);
  const geminiService = createGeminiTaskService(config);
  const audioProcessor = new FfmpegAudioProcessor();

  const service = new FunscholarWhatsAppService(config, firebase, provider, {
    speechService,
    geminiService,
    audioProcessor,
  });

  const app = createApp({
    config,
    firebase,
    provider,
    service,
    speechService,
    geminiService,
    audioProcessor,
  });

  const diagnostics = await verifyFirestoreDiagnostics(firebase, config);

  app.listen(config.port, () => {
    // Log only non-secret operational metadata
    console.log(
      JSON.stringify({
        event: "server_started",
        port: config.port,
        providerMode: provider.mode,
        asrMode: speechService.mode,
        geminiMode: geminiService.mode,
        projectId: diagnostics.projectId,
        firestoreDatabaseId: diagnostics.firestoreDatabaseId,
        firestoreConnected: diagnostics.connected,
        serviceAccountEmail: diagnostics.serviceAccountEmail,
      })
    );
  });
}

void main();
