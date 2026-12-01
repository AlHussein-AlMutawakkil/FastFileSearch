#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <mutex>
#include <atomic>
#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstring>
#include <fstream>
#include <limits>
#include <memory>
#include <unordered_map>

#include "llama.h"
#include "ggml.h"

#define TAG "LlamaAndroidJni"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

struct LlamaHolder {
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    const llama_vocab* vocab = nullptr;
    std::string modelPath;
    std::mutex mtx;
    std::atomic<bool> unloading{false};
    std::atomic<jlong> currentSessionId{0};
    std::atomic<jlong> cancelledUpToSession{0};
    int32_t n_ctx = 3072;
    int32_t n_batch = 256;
    int32_t n_ubatch = 256;
    int32_t n_threads = 4;
};

std::mutex g_registryMutex;
std::unordered_map<jlong, std::shared_ptr<LlamaHolder>> g_holders;
std::atomic<jlong> g_nextHandle{1};

std::shared_ptr<LlamaHolder> findHolder(jlong handle) {
    if (handle <= 0) return nullptr;
    std::lock_guard<std::mutex> lock(g_registryMutex);
    auto it = g_holders.find(handle);
    return (it != g_holders.end()) ? it->second : nullptr;
}

std::shared_ptr<LlamaHolder> removeHolder(jlong handle) {
    if (handle <= 0) return nullptr;
    std::lock_guard<std::mutex> lock(g_registryMutex);
    auto it = g_holders.find(handle);
    if (it == g_holders.end()) return nullptr;
    auto holder = std::move(it->second);
    g_holders.erase(it);
    return holder;
}

void updateAtomicMax(std::atomic<jlong>& target, jlong value) {
    jlong prev = target.load(std::memory_order_acquire);
    while (prev < value && !target.compare_exchange_weak(prev, value, std::memory_order_release, std::memory_order_acquire)) {
    }
}

bool isSessionCancelled(const LlamaHolder* holder, jlong sessionId) {
    if (!holder) return true;
    if (holder->unloading.load(std::memory_order_acquire)) return true;
    return holder->cancelledUpToSession.load(std::memory_order_acquire) >= sessionId;
}

bool llamaAbortCallback(void* data) {
    auto* holder = static_cast<LlamaHolder*>(data);
    if (!holder) return true;
    if (holder->unloading.load(std::memory_order_relaxed)) return true;
    jlong activeSeq = holder->currentSessionId.load(std::memory_order_relaxed);
    if (activeSeq <= 0) return false;
    return holder->cancelledUpToSession.load(std::memory_order_relaxed) >= activeSeq;
}

long long elapsedMsSince(std::chrono::steady_clock::time_point start) {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - start
    ).count();
}

std::string jstringToString(JNIEnv* env, jstring jstr) {
    if (!jstr) return "";
    const char* utfChars = env->GetStringUTFChars(jstr, nullptr);
    if (!utfChars) return "";
    std::string str(utfChars);
    env->ReleaseStringUTFChars(jstr, utfChars);
    return str;
}

std::string toLower(const std::string& input) {
    std::string out = input;
    std::transform(out.begin(), out.end(), out.begin(), [](unsigned char c) {
        return std::tolower(c);
    });
    return out;
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeInit(
    JNIEnv* /*env*/,
    jclass /*clazz*/
) {
    llama_backend_init();
    LOGI("llama_backend_init completed successfully");
}

JNIEXPORT jboolean JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeValidateGgufHeader(
    JNIEnv* env,
    jclass /*clazz*/,
    jstring filePathStr
) {
    if (!filePathStr) return JNI_FALSE;
    std::string path = jstringToString(env, filePathStr);
    if (path.empty()) return JNI_FALSE;

    std::ifstream file(path, std::ios::binary);
    if (!file.is_open()) return JNI_FALSE;

    char magic[4] = {0};
    file.read(magic, 4);
    if (file.gcount() < 4) return JNI_FALSE;

    if (magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F') {
        return JNI_TRUE;
    }
    return JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeLoadModel(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring modelPathStr,
    jint nCtx,
    jint nThreads,
    jboolean useMmap
) {
    if (!modelPathStr) {
        LOGE("nativeLoadModel: modelPath is null");
        return 0;
    }

    const auto loadStart = std::chrono::steady_clock::now();
    std::string path = jstringToString(env, modelPathStr);
    const int32_t targetCtx = std::max(512, (int32_t)nCtx);
    const int32_t targetThreads = std::max(1, std::min(4, (int32_t)nThreads));
    LOGI("Model load start: path=%s n_ctx=%d n_threads=%d mmap=%d",
         path.c_str(), targetCtx, targetThreads, (int)(useMmap == JNI_TRUE));

    llama_model_params mparams = llama_model_default_params();
    mparams.load_mode = (useMmap == JNI_TRUE) ? LLAMA_LOAD_MODE_MMAP : LLAMA_LOAD_MODE_NONE;

    llama_model* model = llama_model_load_from_file(path.c_str(), mparams);
    if (!model) {
        LOGE("Model load failed (load_from_file): path=%s time_ms=%lld",
             path.c_str(), elapsedMsSince(loadStart));
        return 0;
    }

    const llama_vocab* vocab = llama_model_get_vocab(model);
    if (!vocab) {
        LOGE("Model load failed (vocab null): path=%s time_ms=%lld",
             path.c_str(), elapsedMsSince(loadStart));
        llama_model_free(model);
        return 0;
    }

    auto holder = std::make_shared<LlamaHolder>();
    holder->model = model;
    holder->vocab = vocab;
    holder->modelPath = path;
    holder->n_ctx = targetCtx;
    holder->n_batch = 256;
    holder->n_ubatch = 256;
    holder->n_threads = targetThreads;

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = (uint32_t)holder->n_ctx;
    cparams.n_batch = (uint32_t)holder->n_batch;
    cparams.n_ubatch = (uint32_t)holder->n_ubatch;
    cparams.n_threads = holder->n_threads;
    cparams.n_threads_batch = holder->n_threads;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
    cparams.abort_callback = llamaAbortCallback;
    cparams.abort_callback_data = holder.get();

    llama_context* ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("Model load failed (init_from_model): path=%s time_ms=%lld",
             path.c_str(), elapsedMsSince(loadStart));
        holder->model = nullptr;
        llama_model_free(model);
        return 0;
    }

    holder->ctx = ctx;
    llama_set_n_threads(holder->ctx, holder->n_threads, holder->n_threads);
    llama_set_abort_callback(holder->ctx, llamaAbortCallback, holder.get());

    const jlong handle = g_nextHandle.fetch_add(1, std::memory_order_relaxed);
    {
        std::lock_guard<std::mutex> lock(g_registryMutex);
        g_holders[handle] = holder;
    }

    LOGI("Model load complete: handle=%lld n_ctx=%u n_batch=%u n_ubatch=%u n_threads=%d flash_attn=%s time_ms=%lld",
         (long long)handle, llama_n_ctx(ctx), llama_n_batch(ctx), llama_n_ubatch(ctx),
         holder->n_threads, llama_flash_attn_type_name(cparams.flash_attn_type), elapsedMsSince(loadStart));
    return handle;
}

JNIEXPORT jstring JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeGetModelDescription(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle
) {
    auto holder = findHolder(handle);
    if (!holder || !holder->model) {
        return env->NewStringUTF("Unknown GGUF Model");
    }

    char descBuf[256] = {0};
    int res = llama_model_desc(holder->model, descBuf, sizeof(descBuf));
    if (res > 0) {
        return env->NewStringUTF(descBuf);
    }
    return env->NewStringUTF("GGUF Model (CPU NEON)");
}

JNIEXPORT void JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeRequestCancel(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle,
    jlong sessionId
) {
    auto holder = findHolder(handle);
    if (holder) {
        const jlong targetSeq = (sessionId > 0) ? sessionId : std::numeric_limits<jlong>::max();
        updateAtomicMax(holder->cancelledUpToSession, targetSeq);
        LOGI("nativeRequestCancel requested: handle=%lld session=%lld",
             (long long)handle, (long long)targetSeq);
    }
}

JNIEXPORT void JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeUnloadModel(
    JNIEnv* /*env*/,
    jobject /*thiz*/,
    jlong handle
) {
    auto holder = removeHolder(handle);
    if (!holder) {
        LOGI("nativeUnloadModel skipped (already unloaded): handle=%lld", (long long)handle);
        return;
    }

    const auto unloadStart = std::chrono::steady_clock::now();
    LOGI("nativeUnloadModel requested: handle=%lld (signaling abort before mutex)", (long long)handle);

    // Signal immediate abort before waiting on holder->mtx
    holder->unloading.store(true, std::memory_order_release);
    updateAtomicMax(holder->cancelledUpToSession, std::numeric_limits<jlong>::max());

    {
        std::lock_guard<std::mutex> lock(holder->mtx);
        if (holder->ctx) {
            llama_free(holder->ctx);
            holder->ctx = nullptr;
        }
        if (holder->model) {
            llama_model_free(holder->model);
            holder->model = nullptr;
        }
        holder->vocab = nullptr;
    }

    LOGI("nativeUnloadModel lock released & resources freed: handle=%lld wait_and_free_ms=%lld",
         (long long)handle, elapsedMsSince(unloadStart));
}

JNIEXPORT jboolean JNICALL
Java_com_example_fastfilesearch_ai_LlamaCppNativeBridge_nativeGenerateStream(
    JNIEnv* env,
    jobject /*thiz*/,
    jlong handle,
    jlong sessionId,
    jstring systemPromptStr,
    jstring userPromptStr,
    jfloat temperature,
    jfloat topP,
    jint topK,
    jfloat repeatPenalty,
    jint maxTokens,
    jobject callbackObj
) {
    auto holder = findHolder(handle);
    if (!holder || !holder->model || !holder->ctx || !holder->vocab) {
        LOGE("nativeGenerateStream: Invalid model holder handle=%lld", (long long)handle);
        return JNI_FALSE;
    }

    if (!callbackObj) {
        LOGE("nativeGenerateStream: Callback is null");
        return JNI_FALSE;
    }

    jclass cbClass = env->GetObjectClass(callbackObj);
    jmethodID onTokenBytesMethod = env->GetMethodID(cbClass, "onTokenBytes", "([B)V");
    jmethodID onCompleteMethod = env->GetMethodID(cbClass, "onComplete", "()V");
    jmethodID onErrorMethod = env->GetMethodID(cbClass, "onError", "(Ljava/lang/String;)V");
    env->DeleteLocalRef(cbClass);

    if (!onTokenBytesMethod || !onCompleteMethod) {
        LOGE("Failed to find callback method IDs");
        return JNI_FALSE;
    }

    const auto totalStart = std::chrono::steady_clock::now();
    std::lock_guard<std::mutex> lock(holder->mtx);

    if (!holder->model || !holder->ctx || !holder->vocab || isSessionCancelled(holder.get(), sessionId)) {
        LOGI("GenerateStream exit: status=cancelled_before_start handle=%lld session=%lld",
             (long long)handle, (long long)sessionId);
        return JNI_TRUE;
    }

    holder->currentSessionId.store(sessionId, std::memory_order_release);
    llama_set_abort_callback(holder->ctx, llamaAbortCallback, holder.get());

    struct SessionGuard {
        LlamaHolder* h;
        ~SessionGuard() {
            if (h) h->currentSessionId.store(0, std::memory_order_release);
        }
    } sessionGuard{holder.get()};

    std::string systemPrompt = jstringToString(env, systemPromptStr);
    std::string userPrompt = jstringToString(env, userPromptStr);

    // 1. Chat Template resolution
    std::string formattedPrompt;
    bool templateApplied = false;
    const char* tmpl = llama_model_chat_template(holder->model, nullptr);
    char descBuf[256] = {0};
    llama_model_desc(holder->model, descBuf, sizeof(descBuf));
    std::string descLower = toLower(std::string(descBuf) + " " + holder->modelPath);
    const bool isThinkingModel =
        (tmpl != nullptr && (strstr(tmpl, "<think>") != nullptr || strstr(tmpl, "enable_thinking") != nullptr)) ||
        descLower.find("qwen3") != std::string::npos ||
        descLower.find("deepseek-r1") != std::string::npos ||
        descLower.find("qwq") != std::string::npos;

    if (tmpl != nullptr && strlen(tmpl) > 0) {
        llama_chat_message msgs[2];
        msgs[0] = {"system", systemPrompt.c_str()};
        msgs[1] = {"user", userPrompt.c_str()};

        std::vector<char> buf(4096 + systemPrompt.length() * 2 + userPrompt.length() * 2);
        int res = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t)buf.size());
        if (res > (int32_t)buf.size()) {
            buf.resize(res + 256);
            res = llama_chat_apply_template(tmpl, msgs, 2, true, buf.data(), (int32_t)buf.size());
        }
        if (res > 0) {
            formattedPrompt = std::string(buf.data(), res);
            templateApplied = true;
        }
    }

    if (!templateApplied) {
        if (descLower.find("gemma") != std::string::npos) {
            formattedPrompt = "<start_of_turn>user\n" + systemPrompt + "\n\n" + userPrompt + "<end_of_turn>\n<start_of_turn>model\n";
        } else {
            formattedPrompt = "<|im_start|>system\n" + systemPrompt + "<|im_end|>\n"
                            + "<|im_start|>user\n" + userPrompt + "<|im_end|>\n"
                            + "<|im_start|>assistant\n";
        }
    }

    // For reasoning/thinking models (Qwen3 / Qwen3.5 / R1), prefill an empty thinking block
    // matching official enable_thinking=false behavior so the answer streams from the first token.
    if (isThinkingModel && descLower.find("gemma") == std::string::npos) {
        const size_t tailPos = formattedPrompt.rfind("</think>");
        const bool alreadyClosedAtTail = (tailPos != std::string::npos) && (formattedPrompt.size() - tailPos <= 24);
        if (!alreadyClosedAtTail) {
            if (!formattedPrompt.empty() && formattedPrompt.back() != '\n') {
                formattedPrompt += "\n";
            }
            formattedPrompt += "<think>\n\n</think>\n\n";
            LOGI("Thinking bypass prefilled (<think></think>) for immediate response");
        }
    }

    // 2. Tokenize prompt
    int n_tokens = -llama_tokenize(holder->vocab, formattedPrompt.c_str(), (int32_t)formattedPrompt.length(), NULL, 0, true, true);
    if (n_tokens <= 0) n_tokens = 1;
    std::vector<llama_token> prompt_tokens(n_tokens);
    n_tokens = llama_tokenize(holder->vocab, formattedPrompt.c_str(), (int32_t)formattedPrompt.length(),
                              prompt_tokens.data(), (int32_t)prompt_tokens.size(), true, true);
    if (n_tokens <= 0) {
        LOGE("GenerateStream exit: status=error (tokenize=%d) handle=%lld", n_tokens, (long long)handle);
        if (onErrorMethod) {
            jstring errStr = env->NewStringUTF("فشل تحويل نص الإدخال إلى رموز (Tokenize Error)");
            env->CallVoidMethod(callbackObj, onErrorMethod, errStr);
            env->DeleteLocalRef(errStr);
        }
        return JNI_FALSE;
    }
    prompt_tokens.resize(n_tokens);

    if (prompt_tokens.size() >= (size_t)holder->n_ctx) {
        LOGE("GenerateStream exit: status=error (prompt_tokens=%zu >= n_ctx=%d)",
             prompt_tokens.size(), holder->n_ctx);
        if (onErrorMethod) {
            jstring errStr = env->NewStringUTF("حجم بيانات التقرير يتجاوز السعة السياقية المتاحة للنموذج");
            env->CallVoidMethod(callbackObj, onErrorMethod, errStr);
            env->DeleteLocalRef(errStr);
        }
        return JNI_FALSE;
    }

    // 3. Clear memory (KV cache) for fresh generation
    llama_memory_t mem = llama_get_memory(holder->ctx);
    if (mem) {
        llama_memory_clear(mem, true);
    }

    // 4. Chunked Prefill using llama_batch_ext + llama_process (with ggml abort_callback)
    llama_batch_ext* batch = llama_batch_ext_init(holder->ctx);
    if (!batch) {
        LOGE("GenerateStream exit: status=error (llama_batch_ext_init null)");
        if (onErrorMethod) {
            jstring errStr = env->NewStringUTF("فشل تهيئة الدُفعة (llama_batch_ext_init Error)");
            env->CallVoidMethod(callbackObj, onErrorMethod, errStr);
            env->DeleteLocalRef(errStr);
        }
        return JNI_FALSE;
    }

    const int32_t maxBatch = std::max(1, (int32_t)llama_n_batch(holder->ctx));
    const int32_t chunkSize = std::min<int32_t>(256, maxBatch);
    const auto prefillStart = std::chrono::steady_clock::now();
    LOGI("Prefill start: prompt_tokens=%zu n_ctx=%d n_batch=%d n_threads=%d chunk_size=%d session=%lld",
         prompt_tokens.size(), holder->n_ctx, maxBatch, holder->n_threads, chunkSize, (long long)sessionId);

    size_t prefillTokensProcessed = 0;
    llama_pos n_past = 0;
    for (size_t i = 0; i < prompt_tokens.size(); i += (size_t)chunkSize) {
        if (isSessionCancelled(holder.get(), sessionId)) {
            const long long cancelPrefillMs = elapsedMsSince(prefillStart);
            const double prefillTps = (prefillTokensProcessed > 0)
                ? (prefillTokensProcessed / std::max(0.001, cancelPrefillMs / 1000.0))
                : 0.0;
            LOGI("Prefill cancelled before chunk: processed=%zu/%zu prefill_ms=%lld prefill_tok_per_sec=%.2f",
                 prefillTokensProcessed, prompt_tokens.size(), cancelPrefillMs, prefillTps);
            llama_batch_ext_free(batch);
            LOGI("GenerateStream exit: status=cancelled prefill_tok_per_sec=%.2f decode_tok_per_sec=0.00 generated_tokens=0 total_ms=%lld",
                 prefillTps, elapsedMsSince(totalStart));
            return JNI_TRUE;
        }

        const int32_t n_eval = (int32_t)std::min((size_t)chunkSize, prompt_tokens.size() - i);
        llama_batch_ext_clear(batch);
        for (int32_t k = 0; k < n_eval; ++k) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, prompt_tokens[i + (size_t)k]);
            if (idx < 0) {
                LOGE("llama_batch_ext_add_token failed during prefill (err=%d, k=%d)", idx, k);
                llama_batch_ext_free(batch);
                if (onErrorMethod) {
                    jstring errStr = env->NewStringUTF("فشل إعداد رموز السياق للمعالجة");
                    env->CallVoidMethod(callbackObj, onErrorMethod, errStr);
                    env->DeleteLocalRef(errStr);
                }
                return JNI_FALSE;
            }
            const llama_pos pos = n_past + k;
            llama_batch_ext_set_pos(batch, idx, &pos);
            const bool isLastInPrompt = (i + (size_t)k + 1 == prompt_tokens.size());
            llama_batch_ext_set_output_logits(batch, idx, isLastInPrompt);
        }
        n_past += n_eval;

        const int32_t ret = llama_process(holder->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (ret == 2 || isSessionCancelled(holder.get(), sessionId)) {
            const long long abortPrefillMs = elapsedMsSince(prefillStart);
            const double prefillTps = (prefillTokensProcessed > 0)
                ? (prefillTokensProcessed / std::max(0.001, abortPrefillMs / 1000.0))
                : 0.0;
            LOGI("Prefill aborted mid-compute: processed=%zu/%zu ret=%d prefill_ms=%lld prefill_tok_per_sec=%.2f",
                 i + (size_t)n_eval, prompt_tokens.size(), ret, abortPrefillMs, prefillTps);
            llama_batch_ext_free(batch);
            LOGI("GenerateStream exit: status=cancelled prefill_tok_per_sec=%.2f decode_tok_per_sec=0.00 generated_tokens=0 total_ms=%lld",
                 prefillTps, elapsedMsSince(totalStart));
            return JNI_TRUE;
        }
        if (ret != 0) {
            LOGE("llama_process failed during prefill: ret=%d processed=%zu/%zu prefill_ms=%lld",
                 ret, i + (size_t)n_eval, prompt_tokens.size(), elapsedMsSince(prefillStart));
            llama_batch_ext_free(batch);
            if (onErrorMethod) {
                jstring errStr = env->NewStringUTF("فشل معالجة السياق في الذاكرة (Prefill Decode Error)");
                env->CallVoidMethod(callbackObj, onErrorMethod, errStr);
                env->DeleteLocalRef(errStr);
            }
            LOGI("GenerateStream exit: status=error prefill_tok_per_sec=0.00 decode_tok_per_sec=0.00 generated_tokens=0 total_ms=%lld",
                 elapsedMsSince(totalStart));
            return JNI_FALSE;
        }
        prefillTokensProcessed += (size_t)n_eval;
    }

    const long long prefillMs = elapsedMsSince(prefillStart);
    const double prefillTokPerSec = (double)prefillTokensProcessed / std::max(0.001, prefillMs / 1000.0);
    LOGI("Prefill complete: tokens=%zu time_ms=%lld prefill_tok_per_sec=%.2f",
         prefillTokensProcessed, prefillMs, prefillTokPerSec);

    // 5. Setup sampler chain
    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    const int32_t n_vocab = llama_vocab_n_tokens(holder->vocab);
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(n_vocab, 64, repeatPenalty, 0.0f, 0.0f));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(std::max(1, (int)topK)));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(std::max(0.05f, std::min(1.0f, (float)topP)), 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(std::max(0.01f, (float)temperature)));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1337));

    // 6. Autoregressive token generation loop bounded by remaining context capacity
    const int32_t remainingCtx = std::max(1, holder->n_ctx - (int32_t)prompt_tokens.size());
    const int maxGen = std::min(std::max(1, (int)maxTokens), remainingCtx);
    const auto genStart = std::chrono::steady_clock::now();
    int generatedTokens = 0;
    bool exitError = false;
    bool exitCancelled = false;

    for (int step = 0; step < maxGen; ++step) {
        if (isSessionCancelled(holder.get(), sessionId)) {
            exitCancelled = true;
            break;
        }

        const llama_token new_token = llama_sampler_sample(smpl, holder->ctx, -1);
        llama_sampler_accept(smpl, new_token);

        if (llama_vocab_is_eog(holder->vocab, new_token)) {
            break;
        }

        if (generatedTokens == 0) {
            LOGI("First token generated: ttft_ms=%lld decode_first_ms=%lld",
                 elapsedMsSince(totalStart), elapsedMsSince(genStart));
        }
        generatedTokens++;

        char piece[256] = {0};
        int n = llama_token_to_piece(holder->vocab, new_token, piece, sizeof(piece), 0, false);
        if (n > 0) {
            jbyteArray jbytes = env->NewByteArray(n);
            if (!jbytes) {
                exitError = true;
                break;
            }
            env->SetByteArrayRegion(jbytes, 0, n, reinterpret_cast<const jbyte*>(piece));
            env->CallVoidMethod(callbackObj, onTokenBytesMethod, jbytes);
            env->DeleteLocalRef(jbytes);

            if (env->ExceptionCheck()) {
                LOGE("Exception occurred in Kotlin onTokenBytes callback");
                env->ExceptionClear();
                exitError = true;
                break;
            }
        }

        if (isSessionCancelled(holder.get(), sessionId)) {
            exitCancelled = true;
            break;
        }

        llama_batch_ext_clear(batch);
        const int32_t idx = llama_batch_ext_add_token(batch, 0, new_token);
        if (idx < 0) {
            LOGE("llama_batch_ext_add_token failed at step=%d (err=%d)", step, idx);
            exitError = true;
            break;
        }
        const llama_pos pos = n_past;
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, true);
        n_past += 1;

        const int32_t ret = llama_process(holder->ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (ret == 2 || isSessionCancelled(holder.get(), sessionId)) {
            exitCancelled = true;
            break;
        }
        if (ret != 0) {
            LOGE("llama_process failed during decode at step=%d ret=%d", step, ret);
            exitError = true;
            break;
        }
    }

    llama_sampler_free(smpl);
    llama_batch_ext_free(batch);

    if (isSessionCancelled(holder.get(), sessionId)) {
        exitCancelled = true;
    }

    const long long genMs = elapsedMsSince(genStart);
    const double decodeTokPerSec = (generatedTokens > 0)
        ? ((double)generatedTokens / std::max(0.001, genMs / 1000.0))
        : 0.0;
    const char* statusStr = exitCancelled ? "cancelled" : (exitError ? "error" : "completed");
    LOGI("GenerateStream exit: status=%s prefill_tok_per_sec=%.2f decode_tok_per_sec=%.2f generated_tokens=%d gen_ms=%lld total_ms=%lld",
         statusStr, prefillTokPerSec, decodeTokPerSec, generatedTokens, genMs, elapsedMsSince(totalStart));

    if (exitCancelled) {
        return JNI_TRUE;
    }
    if (exitError) {
        if (onErrorMethod) {
            jstring errStr = env->NewStringUTF("تعذر إكمال توليد النص في الذاكرة (Decode Error)");
            env->CallVoidMethod(callbackObj, onErrorMethod, errStr);
            env->DeleteLocalRef(errStr);
        }
        return JNI_FALSE;
    }

    env->CallVoidMethod(callbackObj, onCompleteMethod);
    return JNI_TRUE;
}

} // extern "C"
