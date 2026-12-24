#include "dialog.h"
#include "llama.h"

#include <algorithm>
#include <cerrno>
#include <chrono>
#include <memory>
#include <unistd.h>
#include <vector>

namespace {
using Clock = std::chrono::steady_clock;

bool write_piece(int fd, const char *data, size_t size) {
    while (size > 0) {
        const ssize_t n = write(fd, data, size);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) return false;
        data += n;
        size -= static_cast<size_t>(n);
    }
    return true;
}
}

DialogResult generate_reply(FILE *model_file, const std::string &prompt, int output_fd,
                            int token_limit, DialogMetrics &metrics) {
    constexpr int context_size = 1536;
    constexpr int batch_size = 128;
    if (prompt.empty() || prompt.size() > 16384 || token_limit < 1 || token_limit > 160)
        return DIALOG_INPUT_TOO_LONG;

    const auto start = Clock::now();
    auto elapsed = [&]() {
        return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now() - start).count();
    };
    // Chat text must never reach the Android log.
    llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    llama_backend_init();
    auto model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file_ptr(model_file, model_params), llama_model_free);
    if (!model) return DIALOG_MODEL_ERROR;
    const auto *vocab = llama_model_get_vocab(model.get());
    std::vector<llama_token> tokens(context_size - token_limit);
    const int count = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), tokens.size(), true, true);
    if (count <= 0) return DIALOG_INPUT_TOO_LONG;
    metrics.prompt_tokens = count;

    auto params = llama_context_default_params();
    params.n_ctx = context_size;
    params.n_batch = batch_size;
    params.n_ubatch = batch_size;
    params.n_threads = 4;
    params.n_threads_batch = 4;
    std::unique_ptr<llama_context, decltype(&llama_free)> context(
            llama_init_from_model(model.get(), params), llama_free);
    if (!context) return DIALOG_MODEL_ERROR;
    for (int pos = 0; pos < count; pos += batch_size) {
        const int n = std::min(batch_size, count - pos);
        if (llama_decode(context.get(), llama_batch_get_one(tokens.data() + pos, n)) != 0)
            return DIALOG_MODEL_ERROR;
    }

    std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
    std::vector<char> piece(128);
    for (int i = 0; i < token_limit; ++i) {
        llama_token token = llama_sampler_sample(sampler.get(), context.get(), -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        int length = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, false);
        if (length < 0) {
            piece.resize(-length);
            length = llama_token_to_piece(vocab, token, piece.data(), piece.size(), 0, false);
        }
        if (length < 0 || !write_piece(output_fd, piece.data(), length)) return DIALOG_IO_ERROR;
        if (++metrics.reply_tokens == 1) metrics.first_ms = elapsed();
        if (i + 1 == token_limit) {
            metrics.capped = true;
            break;
        }
        if (llama_decode(context.get(), llama_batch_get_one(&token, 1)) != 0) return DIALOG_MODEL_ERROR;
    }
    metrics.elapsed_ms = elapsed();
    return DIALOG_OK;
}
