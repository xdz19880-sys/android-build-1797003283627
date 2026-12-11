#include <jni.h>
#include <string>
#include <vector>
#include <mutex>
#include <algorithm>
#include <climits>
#include <android/log.h>
#include "llama.h"

#define LOG_TAG "TITAN_NATIVE"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::mutex g_mutex;
static llama_model *g_model = nullptr;
static bool g_backend_ready = false;
static int32_t g_context_size = 1024;
static int32_t g_threads = 4;

static void unload_locked() {
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_titanai_offline_LocalEngine_loadModel(
        JNIEnv *env, jclass, jstring jpath, jint contextSize, jint threads) {
    if (!jpath) return JNI_FALSE;
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return JNI_FALSE;

    std::lock_guard<std::mutex> lock(g_mutex);
    unload_locked();

    if (!g_backend_ready) {
        llama_backend_init();
        g_backend_ready = true;
    }

    g_context_size = std::max(512, std::min(2048, static_cast<int32_t>(contextSize)));
    g_threads = std::max(2, std::min(4, static_cast<int32_t>(threads)));

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0; // CPU-only path for Helio G85.
    mp.load_mode = LLAMA_LOAD_MODE_MMAP;

    g_model = llama_model_load_from_file(path, mp);
    env->ReleaseStringUTFChars(jpath, path);

    if (!g_model) {
        LOGE("Model load failed");
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_titanai_offline_LocalEngine_generate(
        JNIEnv *env, jclass, jstring jprompt, jint maxTokens, jfloat temperature, jstring jsystemPrompt) {
    if (!jprompt) return env->NewStringUTF("اكتب سؤالاً أولاً.");

    const char *raw = env->GetStringUTFChars(jprompt, nullptr);
    if (!raw) return env->NewStringUTF("تعذر قراءة النص.");
    std::string user(raw);
    env->ReleaseStringUTFChars(jprompt, raw);
    std::string system = "أنت TITAN AI، مساعد محلي مفيد. نفّذ طلب المستخدم مباشرة عندما يكون ممكناً. أجب بلغة المستخدم بوضوح ودقة.";
    if (jsystemPrompt) {
        const char *sys = env->GetStringUTFChars(jsystemPrompt, nullptr);
        if (sys) { system.assign(sys); env->ReleaseStringUTFChars(jsystemPrompt, sys); }
    }

    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model) return env->NewStringUTF("لم يتم تحميل نموذج محلي.");

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(g_context_size);
    cp.n_batch = 128;
    cp.n_ubatch = 64;
    cp.n_threads = g_threads;
    cp.n_threads_batch = g_threads;
    cp.offload_kqv = false;

    llama_context *ctx = llama_init_from_model(g_model, cp);
    if (!ctx) return env->NewStringUTF("تعذر إنشاء سياق النموذج؛ جرّب سياقاً أصغر.");

    const char *chat_template = llama_model_chat_template(g_model, nullptr);
    llama_chat_message msgs[2] = {
        {"system", system.c_str()},
        {"user", user.c_str()}
    };

    std::string prompt;
    if (chat_template) {
        int32_t cap = static_cast<int32_t>((user.size() + 160) * 8 + 1024);
        std::vector<char> formatted(static_cast<size_t>(cap));
        int32_t n = llama_chat_apply_template(
                chat_template, msgs, 2, true, formatted.data(), cap);
        if (n > 0 && n < cap) prompt.assign(formatted.data(), static_cast<size_t>(n));
    }
    if (prompt.empty()) {
        prompt = "System: " + system + "\nUser: " + user + "\nAssistant: ";
    }

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    int32_t token_count = llama_tokenize(
            vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
            nullptr, 0, true, true);

    if (token_count == INT32_MIN || token_count == 0) {
        llama_free(ctx);
        return env->NewStringUTF("تعذر تحويل النص إلى رموز.");
    }
    if (token_count < 0) token_count = -token_count;

    // Keep prompt + generation within the configured context.
    if (token_count < 1 || token_count >= g_context_size) {
        llama_free(ctx);
        LOGE("Prompt exceeds context: prompt_tokens=%d context=%d", token_count, g_context_size);
        return env->NewStringUTF("نص المحادثة أطول من سعة النموذج. ابدأ محادثة جديدة أو اختر سياقاً أكبر.");
    }

    // Reserve only the context that is actually available. This avoids rejecting
    // otherwise valid prompts when Coding Mode requests a large output budget.
    const int32_t available_tokens = g_context_size - token_count;
    const int32_t generation_limit = std::min(
            available_tokens,
            std::max(1, std::min(384, static_cast<int>(maxTokens))));
    if (generation_limit < 1) {
        llama_free(ctx);
        return env->NewStringUTF("لا توجد مساحة كافية للإجابة داخل سياق النموذج.");
    }

    std::vector<llama_token> tokens(static_cast<size_t>(token_count));
    int32_t n_tokens = llama_tokenize(
            vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
            tokens.data(), token_count, true, true);
    if (n_tokens <= 0) {
        llama_free(ctx);
        LOGE("Tokenization failed: result=%d", n_tokens);
        return env->NewStringUTF("تعذر تحويل نص الطلب إلى رموز النموذج.");
    }

    // llama_decode accepts at most n_batch tokens per call. The previous code
    // submitted the entire prompt in one batch even when it exceeded 128 tokens,
    // causing the generic 'فشل تحليل السؤال' error on ordinary Arabic prompts.
    const int32_t prompt_batch_size = std::max(1, static_cast<int32_t>(cp.n_batch));
    llama_batch batch = llama_batch_init(std::min(prompt_batch_size, n_tokens), 0, 1);
    bool prompt_decode_ok = true;
    for (int32_t offset = 0; offset < n_tokens; offset += prompt_batch_size) {
        const int32_t count = std::min(prompt_batch_size, n_tokens - offset);
        batch.n_tokens = count;
        for (int32_t i = 0; i < count; ++i) {
            const int32_t token_index = offset + i;
            batch.token[i] = tokens[static_cast<size_t>(token_index)];
            batch.pos[i] = token_index;
            batch.n_seq_id[i] = 1;
            batch.seq_id[i][0] = 0;
            batch.logits[i] = (token_index == n_tokens - 1);
        }
        const int decode_result = llama_decode(ctx, batch);
        if (decode_result != 0) {
            LOGE("Prompt decode failed: code=%d offset=%d count=%d total=%d n_batch=%u",
                 decode_result, offset, count, n_tokens, cp.n_batch);
            prompt_decode_ok = false;
            break;
        }
    }
    if (!prompt_decode_ok) {
        llama_batch_free(batch);
        llama_free(ctx);
        return env->NewStringUTF("تعذر تمرير نص الطلب إلى النموذج. راجع سجل TITAN لمعرفة رمز الخطأ.");
    }

    llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    llama_sampler *sampler = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.90f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(
            std::max(0.1f, std::min(1.2f, temperature))));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string output;
    for (int i = 0; i < generation_limit; ++i) {
        llama_token id = llama_sampler_sample(sampler, ctx, -1);
        if (llama_vocab_is_eog(vocab, id)) break;

        char piece[512];
        int32_t n = llama_token_to_piece(vocab, id, piece, sizeof(piece), 0, true);
        if (n > 0) output.append(piece, static_cast<size_t>(n));

        llama_token next = id;
        llama_batch one = llama_batch_get_one(&next, 1);
        const int decode_result = llama_decode(ctx, one);
        if (decode_result != 0) {
            LOGE("Generation decode failed: code=%d generated=%zu", decode_result, output.size());
            break;
        }
    }

    llama_sampler_free(sampler);
    llama_batch_free(batch);
    llama_free(ctx);

    if (output.empty()) output = "لم ينتج النموذج نصاً. تحقق من توافق ملف GGUF.";
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_titanai_offline_LocalEngine_unload(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    unload_locked();
}
