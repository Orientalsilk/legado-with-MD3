package io.legado.app.help.readaloud.online;

/** PCM sink contract shared by the online clients. */
public interface TtsStreamSink {
    void onStart(int sampleRate);
    void onPcmAvailable(byte[] pcm, int offset, int length);
    void onDone();
    void onError(String message);
    int getTargetSampleRate(int fallbackRate);
}
