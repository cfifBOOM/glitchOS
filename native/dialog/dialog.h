#pragma once

#include <cstdio>
#include <string>

struct DialogMetrics {
    int prompt_tokens = 0;
    int reply_tokens = 0;
    long long first_ms = 0;
    long long elapsed_ms = 0;
    bool capped = false;
};

enum DialogResult { DIALOG_OK, DIALOG_MODEL_ERROR, DIALOG_INPUT_TOO_LONG, DIALOG_IO_ERROR };

DialogResult generate_reply(FILE *model_file, const std::string &prompt, int output_fd,
                            int token_limit, DialogMetrics &metrics);
