package io.legado.app.help.readaloud.online;

/** Decoded PCM16 mono payload and its sample rate. */
public final class OnlineAudioData {
    public final byte[] pcm;
    public final int sampleRate;

    public OnlineAudioData(byte[] pcm, int sampleRate) {
        this.pcm = pcm;
        this.sampleRate = sampleRate;
    }
}
