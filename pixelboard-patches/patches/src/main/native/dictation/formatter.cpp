#include <jni.h>

#include <chrono>
#include <memory>
#include <string>
#include <vector>

#include "llama.h"

using Clock = std::chrono::steady_clock;

namespace {
constexpr int max_output = 384;

struct Formatter {
    llama_model *model = nullptr;
    llama_context *context = nullptr;
    Clock::time_point deadline;

    ~Formatter() {
        if (context) llama_free(context);
        if (model) llama_model_free(model);
    }
};

jbyteArray to_bytes(JNIEnv *env, const std::string &output) {
    auto result = env->NewByteArray(output.size());
    if (result) env->SetByteArrayRegion(result, 0, output.size(),
            reinterpret_cast<const jbyte *>(output.data()));
    return result;
}

bool expired(void *data) {
    return Clock::now() >= static_cast<Formatter *>(data)->deadline;
}
}

#define FORMATTER_JNI(name) Java_com_akshaykadam_pixelboard_extension_advancedvoice_LocalDictationFormatter_##name

extern "C" JNIEXPORT jlong JNICALL FORMATTER_JNI(open)(
        JNIEnv *env, jclass, jstring path, jint context_size) {
    static const bool initialized = [] {
        llama_backend_init();
        return true;
    }();
    auto formatter = std::make_unique<Formatter>();
    const char *filename = env->GetStringUTFChars(path, nullptr);
    if (!filename) return 0;
    formatter->model = llama_model_load_from_file(filename, llama_model_default_params());
    env->ReleaseStringUTFChars(path, filename);
    if (!formatter->model) return 0;

    auto params = llama_context_default_params();
    params.n_ctx = context_size;
    params.n_batch = context_size;
    params.n_ubatch = 256;
    params.n_threads = 4;
    params.n_threads_batch = 4;
    formatter->context = llama_init_from_model(formatter->model, params);
    if (!formatter->context) return 0;
    llama_set_abort_callback(formatter->context, expired, formatter.get());
    return reinterpret_cast<jlong>(formatter.release());
}

extern "C" JNIEXPORT jbyteArray JNICALL FORMATTER_JNI(generate)(
        JNIEnv *env, jclass, jlong handle, jbyteArray input, jint timeout_ms, jobject partial) {
    auto *formatter = reinterpret_cast<Formatter *>(handle);
    formatter->deadline = Clock::now() + std::chrono::milliseconds(timeout_ms);
    const auto *vocab = llama_model_get_vocab(formatter->model);
    std::string prompt(env->GetArrayLength(input), '\0');
    env->GetByteArrayRegion(input, 0, prompt.size(), reinterpret_cast<jbyte *>(prompt.data()));
    if (env->ExceptionCheck()) return nullptr;

    auto *context = formatter->context;
    std::vector<llama_token> tokens(llama_n_ctx(context) - max_output);
    const int count = llama_tokenize(vocab, prompt.data(), prompt.size(),
            tokens.data() + 1, tokens.size() - 1, false, true);
    if (count <= 0) return nullptr;
    tokens[0] = llama_vocab_bos(vocab);
    if (tokens[0] == LLAMA_TOKEN_NULL) return nullptr;

    llama_memory_clear(llama_get_memory(context), true);
    if (llama_decode(context, llama_batch_get_one(tokens.data(), count + 1)) != 0) return nullptr;

    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(
            llama_sampler_chain_init(llama_sampler_chain_default_params()),
            llama_sampler_free);
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_penalties(48, 1.05f, 0.0f, 0.0f));
    llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());
    jmethodID update = nullptr;
    if (partial) {
        auto callback_class = env->GetObjectClass(partial);
        update = env->GetMethodID(callback_class, "test", "(Ljava/lang/Object;)Z");
        if (!update) return nullptr;
    }
    auto next_update = Clock::now();
    std::string output;
    for (int index = 0; index < max_output && !expired(formatter); ++index) {
        auto token = llama_sampler_sample(sampler.get(), context, -1);
        if (llama_vocab_is_eog(vocab, token)) return to_bytes(env, output);
        char piece[256];
        const int size = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, false);
        if (size < 0) return nullptr;
        output.append(piece, size);
        if (update && Clock::now() >= next_update && !output.empty()) {
            auto bytes = to_bytes(env, output);
            if (!bytes || env->ExceptionCheck()) return nullptr;
            bool keep_going = env->CallBooleanMethod(partial, update, bytes);
            env->DeleteLocalRef(bytes);
            if (env->ExceptionCheck() || !keep_going) return nullptr;
            next_update = Clock::now() + std::chrono::milliseconds(80);
        }
        if (llama_decode(context, llama_batch_get_one(&token, 1)) != 0) return nullptr;
    }
    return partial && !expired(formatter) ? to_bytes(env, output) : nullptr;
}

extern "C" JNIEXPORT void JNICALL FORMATTER_JNI(close)(JNIEnv *, jclass, jlong handle) {
    delete reinterpret_cast<Formatter *>(handle);
}
