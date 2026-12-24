#include <android/log.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/un.h>
#include <unistd.h>

#define LOG_TAG "glitchos_perfd"
#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define ALOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

constexpr const char* kSockPath = "/data/misc/glitchos/perfd.sock";
constexpr const char* kProfilePath = "/data/misc/glitchos/perf_profile";
constexpr const char* kActivePath = "/data/misc/glitchos/perf_active";
constexpr const char* kRootCtlScript = "/product/etc/glitchos_root_ctl.sh";

constexpr const char* kP0Min = "/sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq";
constexpr const char* kP0Max = "/sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq";
constexpr const char* kP4Min = "/sys/devices/system/cpu/cpufreq/policy4/scaling_min_freq";
constexpr const char* kP4Max = "/sys/devices/system/cpu/cpufreq/policy4/scaling_max_freq";

volatile sig_atomic_t gRunning = 1;

void onSignal(int) {
    gRunning = 0;
}

bool writeText(const char* path, const char* value) {
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    if (fd < 0) return false;
    size_t len = strlen(value);
    ssize_t n = write(fd, value, len);
    close(fd);
    return n == static_cast<ssize_t>(len);
}

bool readLine(const char* path, char* buf, size_t cap) {
    if (cap == 0) return false;
    buf[0] = '\0';
    int fd = open(path, O_RDONLY | O_NOFOLLOW | O_NONBLOCK | O_CLOEXEC);
    if (fd < 0) return false;
    ssize_t n = read(fd, buf, cap - 1);
    close(fd);
    if (n <= 0) return false;
    buf[n] = '\0';
    while (n > 0 && (buf[n - 1] == '\n' || buf[n - 1] == '\r' || buf[n - 1] == ' ' || buf[n - 1] == '\t')) {
        buf[--n] = '\0';
    }
    return n > 0;
}

void writeStatus(const char* mode) {
    char p4max[32] = "0";
    char p0max[32] = "0";
    readLine(kP4Max, p4max, sizeof(p4max));
    readLine(kP0Max, p0max, sizeof(p0max));
    char tmpPath[96];
    snprintf(tmpPath, sizeof(tmpPath), "%s.tmp", kActivePath);
    int fd = open(tmpPath, O_WRONLY | O_CREAT | O_EXCL | O_NOFOLLOW | O_CLOEXEC, 0644);
    if (fd >= 0) {
        char out[128];
        int len = snprintf(out, sizeof(out), "%s %s %s\n", mode, p4max, p0max);
        if (len > 0) (void)write(fd, out, static_cast<size_t>(len));
        (void)fchmod(fd, 0644);
        close(fd);
        (void)rename(tmpPath, kActivePath);
    }
}

void spawnPrivilegedHelper(const char* action, int screenOutput = -1, uid_t sender = 0) {
    pid_t pid = fork();
    if (pid == 0) {
        if (screenOutput >= 0) {
            if (screenOutput == STDOUT_FILENO || dup2(screenOutput, STDOUT_FILENO) < 0) _exit(127);
            close(screenOutput);
        }
        // A fixed action in the init service domain. No shell command text or su.
        char caller[16];
        snprintf(caller, sizeof(caller), "%u", static_cast<unsigned>(sender));
        execl("/system/bin/sh", "sh", kRootCtlScript, action, caller, static_cast<char*>(nullptr));
        _exit(127);
    } else if (pid < 0) {
        ALOGW("fork failed for %s: %s", action, strerror(errno));
    }
}

// 1.4.0 created these three files under a different UID in a sticky directory.
void removeLegacyCapture() {
    unlink("/data/misc/glitchos/screen_share.png");
    unlink("/data/misc/glitchos/screen_ui.xml");
    unlink("/data/misc/glitchos/screen_done");
}

void handleScreenRequest(const char* raw, size_t len, uid_t sender) {
    constexpr size_t prefix = sizeof("screencap ") - 1;
    if (sender == static_cast<uid_t>(-1) || sender < 10000 || len != prefix + 32 ||
            memcmp(raw, "screencap ", prefix) != 0) return;
    const char* nonce = raw + prefix;
    for (size_t i = 0; i < 32; i++) {
        if (!((nonce[i] >= '0' && nonce[i] <= '9') ||
              (nonce[i] >= 'a' && nonce[i] <= 'f'))) return;
    }
    removeLegacyCapture();
    char path[80];
    snprintf(path, sizeof(path), "/data/misc/glitchos/screen-%.32s", nonce);
    // Metadata only: never create, truncate, follow links or request DAC override.
    // The app owns the 0600 file and removes its own name in the sticky directory.
    int fd = open(path, O_PATH | O_NOFOLLOW | O_CLOEXEC);
    if (fd < 0) return;
    struct stat st{};
    if (fstat(fd, &st) == 0 && S_ISREG(st.st_mode) && (st.st_mode & 07777) == 0600 &&
            st.st_uid == sender && st.st_nlink == 1 && st.st_size == 0) {
        spawnPrivilegedHelper("screencap", fd);
    }
    close(fd);
}

void handleCommand(const char* raw, uid_t sender = 0) {
    if (!raw || !raw[0]) return;
    char clean[64];
    size_t i = 0;
    while (raw[i] && i < sizeof(clean) - 1) {
        char c = raw[i];
        if (c == '\n' || c == '\r') break;
        clean[i++] = (c >= 'A' && c <= 'Z') ? static_cast<char>(c - 'A' + 'a') : c;
    }
    clean[i] = '\0';

    if (strcmp(clean, "max") == 0) {
        writeText(kP0Max, "1766400");
        writeText(kP0Min, "1056000");
        writeText(kP4Max, "2803200");
        writeText(kP4Min, "1459200");
        writeStatus("max");
    } else if (strcmp(clean, "eco") == 0) {
        writeText(kP0Min, "300000");
        writeText(kP0Max, "1516800");
        writeText(kP4Min, "825600");
        writeText(kP4Max, "1536000");
        writeStatus("eco");
    } else if (strcmp(clean, "balanced") == 0) {
        writeText(kP0Min, "300000");
        writeText(kP0Max, "1766400");
        writeText(kP4Min, "825600");
        writeText(kP4Max, "2803200");
        writeStatus("balanced");
    } else if (sender < 10000 || sender > 19999 || strcmp(clean, raw) != 0) {
        // The performance profile file and uncredentialed datagrams cannot select root.
        return;
    } else if (strcmp(clean, "root ksu") == 0) {
        spawnPrivilegedHelper("ksu", -1, sender);
    } else if (strcmp(clean, "root magisk") == 0) {
        spawnPrivilegedHelper("magisk", -1, sender);
    } else if (strcmp(clean, "root none") == 0) {
        spawnPrivilegedHelper("none", -1, sender);
    }
}

}  // namespace

int main(int argc, char** argv) {
    if (argc != 1) {
        if (argc != 2 || getuid() != 0 || strcmp(argv[1], "boot_sync") != 0) return 1;
        execl("/system/bin/sh", "sh", kRootCtlScript, "boot_sync", static_cast<char*>(nullptr));
        return 1;
    }
    signal(SIGTERM, onSignal);
    signal(SIGINT, onSignal);
    signal(SIGCHLD, SIG_IGN);

    char initial[32];
    if (readLine(kProfilePath, initial, sizeof(initial))) {
        handleCommand(initial);
    } else {
        handleCommand("balanced");
    }

    int sock = socket(AF_UNIX, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (sock < 0) {
        ALOGW("socket failed: %s", strerror(errno));
        return 1;
    }

    unlink(kSockPath);
    struct sockaddr_un addr {};
    addr.sun_family = AF_UNIX;
    strncpy(addr.sun_path, kSockPath, sizeof(addr.sun_path) - 1);

    if (bind(sock, reinterpret_cast<struct sockaddr*>(&addr), sizeof(addr)) < 0) {
        ALOGW("bind %s failed: %s", kSockPath, strerror(errno));
        close(sock);
        return 1;
    }
    (void)chmod(kSockPath, 0666);
    ALOGI("glitchos_perfd ready on %s", kSockPath);

    removeLegacyCapture();
    int enable = 1;
    bool useCred = setsockopt(sock, SOL_SOCKET, SO_PASSCRED, &enable, sizeof(enable)) == 0;
    char buf[64];
    while (gRunning) {
        alignas(cmsghdr) char control[CMSG_SPACE(sizeof(struct ucred))]{};
        iovec payload{buf, sizeof(buf) - 1};
        msghdr msg{};
        msg.msg_iov = &payload;
        msg.msg_iovlen = 1;
        msg.msg_control = control;
        msg.msg_controllen = sizeof(control);
        ssize_t n = recvmsg(sock, &msg, MSG_CMSG_CLOEXEC);
        if (n < 0) {
            if (errno == EINTR) continue;
            break;
        }
        uid_t sender = static_cast<uid_t>(-1);
        for (cmsghdr* header = CMSG_FIRSTHDR(&msg); header; header = CMSG_NXTHDR(&msg, header)) {
            if (header->cmsg_level != SOL_SOCKET) continue;
            if (header->cmsg_type == SCM_CREDENTIALS && header->cmsg_len == CMSG_LEN(sizeof(ucred))) {
                struct ucred cred{};
                memcpy(&cred, CMSG_DATA(header), sizeof(cred));
                sender = cred.uid;
            } else if (header->cmsg_type == SCM_RIGHTS) {
                // This protocol never accepts file descriptors from senders.
                size_t count = (header->cmsg_len - CMSG_LEN(0)) / sizeof(int);
                for (size_t i = 0; i < count; i++) {
                    int fd;
                    memcpy(&fd, CMSG_DATA(header) + i * sizeof(fd), sizeof(fd));
                    close(fd);
                }
            }
        }
        if (n == 0) continue;
        if (n >= 10 && memcmp(buf, "screencap ", 10) == 0) {
            if (useCred && !(msg.msg_flags & (MSG_TRUNC | MSG_CTRUNC)))
                handleScreenRequest(buf, static_cast<size_t>(n), sender);
            continue;
        }
        buf[n] = '\0';
        if (useCred && !(msg.msg_flags & (MSG_TRUNC | MSG_CTRUNC))
                && !memchr(buf, 0, static_cast<size_t>(n))) handleCommand(buf, sender);
    }

    close(sock);
    unlink(kSockPath);
    return 0;
}
