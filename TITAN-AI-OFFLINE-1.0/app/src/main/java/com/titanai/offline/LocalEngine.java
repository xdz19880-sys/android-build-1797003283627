package com.titanai.offline;

/** JNI adapter for the pinned llama.cpp CPU runtime. */
public final class LocalEngine {
    private static boolean loaded;
    static { try { System.loadLibrary("titan_llama"); loaded = true; } catch (UnsatisfiedLinkError e) { loaded = false; } }
    private LocalEngine() {}
    public static boolean isAvailable() { return loaded; }
    public static native boolean loadModel(String absolutePath, int contextSize, int threads);
    public static native String generate(String prompt, int maxTokens, float temperature, String systemPrompt);
    public static native void unload();
}
