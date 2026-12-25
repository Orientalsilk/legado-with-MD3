package io.legado.app.help.readaloud.online;

/** Minimal engine identity passed to the migrated MultiTTS online clients. */
public final class OnlineEngine {
    public String code = "";
    public String name = "";
    public String type = "";
    public String param = "";
    public String url = "";
    public String header = "";

    public OnlineEngine() {}

    public OnlineEngine(String code, String name) {
        this.code = code;
        this.name = name;
    }
}
