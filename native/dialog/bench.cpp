#include "dialog.h"

#include <cstdlib>
#include <iostream>
#include <iterator>
#include <memory>
#include <sys/resource.h>
#include <unistd.h>

int main(int argc, char **argv) {
    if (argc != 3) return 64;
    std::unique_ptr<FILE, decltype(&fclose)> model(fopen(argv[1], "rb"), fclose);
    if (!model) return 66;
    std::string prompt(std::istreambuf_iterator<char>(std::cin), {});
    DialogMetrics metrics;
    auto result = generate_reply(model.get(), prompt, STDOUT_FILENO, atoi(argv[2]), metrics);
    rusage usage{};
    getrusage(RUSAGE_SELF, &usage);
    fprintf(stderr, "result=%d prompt=%d tokens=%d first_ms=%lld elapsed_ms=%lld rss_kib=%ld capped=%d\n",
            result, metrics.prompt_tokens, metrics.reply_tokens, metrics.first_ms,
            metrics.elapsed_ms, usage.ru_maxrss, metrics.capped);
    return result;
}
