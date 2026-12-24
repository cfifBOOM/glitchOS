#include <android/log.h>
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <netdb.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <time.h>
#include <unistd.h>

#include <atomic>
#include <chrono>
#include <deque>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#define LOG_TAG "GlitchVpnJni"
#define ALOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define ALOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

constexpr uint16_t kMss = 1360;
constexpr size_t kMaxSessions = 256;
constexpr int64_t kIdleTimeoutMs = 90000;
constexpr int64_t kRtoMs = 450;

std::atomic<bool> gStopFlag{false};
std::mutex gWakeMu;
int gWakeWriteFd = -1;

struct FlowKey {
    uint32_t src_ip;
    uint16_t src_port;
    uint32_t dst_ip;
    uint16_t dst_port;

    bool operator<(const FlowKey& o) const {
        if (src_port != o.src_port) return src_port < o.src_port;
        if (dst_ip != o.dst_ip) return dst_ip < o.dst_ip;
        if (dst_port != o.dst_port) return dst_port < o.dst_port;
        return src_ip < o.src_ip;
    }
};

struct ProxyConfig {
    std::string host;
    int port = 1080;
    bool is_http = false;
    std::string user;
    std::string pass;
};

int64_t nowMs() {
    using namespace std::chrono;
    return duration_cast<milliseconds>(steady_clock::now().time_since_epoch()).count();
}

uint16_t readBe16(const uint8_t* p) {
    return static_cast<uint16_t>((p[0] << 8) | p[1]);
}

uint32_t readBe32(const uint8_t* p) {
    return (static_cast<uint32_t>(p[0]) << 24) |
           (static_cast<uint32_t>(p[1]) << 16) |
           (static_cast<uint32_t>(p[2]) << 8) |
           static_cast<uint32_t>(p[3]);
}

void writeBe16(uint8_t* p, uint16_t v) {
    p[0] = static_cast<uint8_t>((v >> 8) & 0xFF);
    p[1] = static_cast<uint8_t>(v & 0xFF);
}

void writeBe32(uint8_t* p, uint32_t v) {
    p[0] = static_cast<uint8_t>((v >> 24) & 0xFF);
    p[1] = static_cast<uint8_t>((v >> 16) & 0xFF);
    p[2] = static_cast<uint8_t>((v >> 8) & 0xFF);
    p[3] = static_cast<uint8_t>(v & 0xFF);
}

uint16_t checksum16(const uint8_t* data, size_t len, uint32_t sum = 0) {
    size_t i = 0;
    while (i + 1 < len) {
        sum += static_cast<uint32_t>((data[i] << 8) | data[i + 1]);
        i += 2;
    }
    if (i < len) {
        sum += static_cast<uint32_t>(data[i] << 8);
    }
    while (sum >> 16) {
        sum = (sum & 0xFFFFu) + (sum >> 16);
    }
    return static_cast<uint16_t>(~sum & 0xFFFFu);
}

uint16_t transportChecksum(uint32_t src_ip, uint32_t dst_ip, uint8_t proto,
                           const uint8_t* seg, size_t seg_len) {
    uint32_t sum = 0;
    sum += (src_ip >> 16) & 0xFFFFu;
    sum += src_ip & 0xFFFFu;
    sum += (dst_ip >> 16) & 0xFFFFu;
    sum += dst_ip & 0xFFFFu;
    sum += proto;
    sum += static_cast<uint32_t>(seg_len);
    return checksum16(seg, seg_len, sum);
}

std::string base64Encode(const std::string& in) {
    static const char kTbl[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    std::string out;
    out.reserve(((in.size() + 2) / 3) * 4);
    int val = 0;
    int valb = -6;
    for (unsigned char c : in) {
        val = (val << 8) + c;
        valb += 8;
        while (valb >= 0) {
            out.push_back(kTbl[(val >> valb) & 0x3F]);
            valb -= 6;
        }
    }
    if (valb > -6) out.push_back(kTbl[((val << 8) >> (valb + 8)) & 0x3F]);
    while (out.size() % 4) out.push_back('=');
    return out;
}

bool setNonBlocking(int fd, bool nb) {
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags < 0) return false;
    if (nb) flags |= O_NONBLOCK;
    else flags &= ~O_NONBLOCK;
    return fcntl(fd, F_SETFL, flags) == 0;
}

bool writeFullTimeout(int fd, const uint8_t* data, size_t len, int timeout_ms) {
    size_t sent = 0;
    int64_t deadline = nowMs() + timeout_ms;
    while (sent < len && !gStopFlag.load()) {
        ssize_t n = send(fd, data + sent, len - sent, MSG_NOSIGNAL);
        if (n > 0) {
            sent += static_cast<size_t>(n);
            continue;
        }
        if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            int rem = static_cast<int>(deadline - nowMs());
            if (rem <= 0) return false;
            struct pollfd pfd { fd, POLLOUT, 0 };
            if (poll(&pfd, 1, rem) <= 0) return false;
            continue;
        }
        return false;
    }
    return sent == len;
}

bool readFullTimeout(int fd, uint8_t* data, size_t len, int timeout_ms) {
    size_t got = 0;
    int64_t deadline = nowMs() + timeout_ms;
    while (got < len && !gStopFlag.load()) {
        ssize_t n = recv(fd, data + got, len - got, 0);
        if (n > 0) {
            got += static_cast<size_t>(n);
            continue;
        }
        if (n == 0) return false;
        if (errno == EAGAIN || errno == EWOULDBLOCK) {
            int rem = static_cast<int>(deadline - nowMs());
            if (rem <= 0) return false;
            struct pollfd pfd { fd, POLLIN, 0 };
            if (poll(&pfd, 1, rem) <= 0) return false;
            continue;
        }
        return false;
    }
    return got == len;
}

struct JniProtector {
    JavaVM* vm = nullptr;
    jobject service_global = nullptr;
    jmethodID protect_mid = nullptr;

    bool protectFd(int fd) const {
        if (!vm || !service_global || !protect_mid) return false;
        JNIEnv* env = nullptr;
        bool detach = false;
        jint st = vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6);
        if (st == JNI_EDETACHED) {
            if (vm->AttachCurrentThread(&env, nullptr) != 0) return false;
            detach = true;
        } else if (st != JNI_OK || !env) {
            return false;
        }
        jboolean ok = env->CallBooleanMethod(service_global, protect_mid, static_cast<jint>(fd));
        if (env->ExceptionCheck()) env->ExceptionClear();
        if (detach) vm->DetachCurrentThread();
        return ok == JNI_TRUE;
    }
};

int connectUpstreamViaProxy(const ProxyConfig& cfg, const JniProtector& protector,
                            uint32_t dst_ip, uint16_t dst_port, int timeout_ms) {
    struct addrinfo hints {};
    hints.ai_socktype = SOCK_STREAM;
    hints.ai_family = AF_UNSPEC;
    char port_str[16];
    snprintf(port_str, sizeof(port_str), "%d", cfg.port);

    struct addrinfo* res = nullptr;
    if (getaddrinfo(cfg.host.c_str(), port_str, &hints, &res) != 0 || !res) {
        return -1;
    }

    int fd = -1;
    for (struct addrinfo* ai = res; ai != nullptr; ai = ai->ai_next) {
        fd = socket(ai->ai_family, ai->ai_socktype | SOCK_CLOEXEC, ai->ai_protocol);
        if (fd < 0) continue;
        if (!protector.protectFd(fd)) {
            close(fd);
            fd = -1;
            continue;
        }
        setNonBlocking(fd, true);
        int rc = connect(fd, ai->ai_addr, ai->ai_addrlen);
        if (rc < 0 && errno != EINPROGRESS) {
            close(fd);
            fd = -1;
            continue;
        }
        if (rc < 0) {
            struct pollfd pfd { fd, POLLOUT, 0 };
            int pr = poll(&pfd, 1, timeout_ms);
            int so_err = 0;
            socklen_t slen = sizeof(so_err);
            if (pr <= 0 || getsockopt(fd, SOL_SOCKET, SO_ERROR, &so_err, &slen) != 0 || so_err != 0) {
                close(fd);
                fd = -1;
                continue;
            }
        }
        break;
    }
    freeaddrinfo(res);
    if (fd < 0) return -1;

    int one = 1;
    setsockopt(fd, IPPROTO_TCP, TCP_NODELAY, &one, sizeof(one));

    if (!cfg.is_http) {
        // SOCKS5 handshake
        bool has_auth = !cfg.user.empty() || !cfg.pass.empty();
        uint8_t greet[4] = { 0x05, static_cast<uint8_t>(has_auth ? 2 : 1), 0x00, 0x02 };
        if (!writeFullTimeout(fd, greet, has_auth ? 4 : 3, timeout_ms)) { close(fd); return -1; }
        uint8_t gresp[2];
        if (!readFullTimeout(fd, gresp, 2, timeout_ms) || gresp[0] != 0x05) { close(fd); return -1; }
        if (gresp[1] == 0x02) {
            std::vector<uint8_t> auth;
            auth.push_back(0x01);
            auth.push_back(static_cast<uint8_t>(std::min<size_t>(255, cfg.user.size())));
            auth.insert(auth.end(), cfg.user.begin(), cfg.user.begin() + std::min<size_t>(255, cfg.user.size()));
            auth.push_back(static_cast<uint8_t>(std::min<size_t>(255, cfg.pass.size())));
            auth.insert(auth.end(), cfg.pass.begin(), cfg.pass.begin() + std::min<size_t>(255, cfg.pass.size()));
            if (!writeFullTimeout(fd, auth.data(), auth.size(), timeout_ms)) { close(fd); return -1; }
            uint8_t aresp[2];
            if (!readFullTimeout(fd, aresp, 2, timeout_ms) || aresp[1] != 0x00) { close(fd); return -1; }
        } else if (gresp[1] != 0x00) {
            close(fd);
            return -1;
        }
        uint8_t req[10] = { 0x05, 0x01, 0x00, 0x01 };
        writeBe32(req + 4, dst_ip);
        writeBe16(req + 8, dst_port);
        if (!writeFullTimeout(fd, req, 10, timeout_ms)) { close(fd); return -1; }
        uint8_t rhead[4];
        if (!readFullTimeout(fd, rhead, 4, timeout_ms) || rhead[0] != 0x05 || rhead[1] != 0x00) {
            close(fd);
            return -1;
        }
        size_t skip = 0;
        if (rhead[3] == 0x01) skip = 6;
        else if (rhead[3] == 0x04) skip = 18;
        else if (rhead[3] == 0x03) {
            uint8_t dlen = 0;
            if (!readFullTimeout(fd, &dlen, 1, timeout_ms)) { close(fd); return -1; }
            skip = static_cast<size_t>(dlen) + 2;
        }
        if (skip > 0) {
            std::vector<uint8_t> junk(skip);
            if (!readFullTimeout(fd, junk.data(), skip, timeout_ms)) { close(fd); return -1; }
        }
    } else {
        // HTTP CONNECT handshake
        char ip_buf[32];
        struct in_addr ina {};
        ina.s_addr = htonl(dst_ip);
        inet_ntop(AF_INET, &ina, ip_buf, sizeof(ip_buf));
        std::string req = "CONNECT " + std::string(ip_buf) + ":" + std::to_string(dst_port)
                + " HTTP/1.1\r\nHost: " + std::string(ip_buf) + ":" + std::to_string(dst_port) + "\r\n";
        if (!cfg.user.empty() || !cfg.pass.empty()) {
            req += "Proxy-Authorization: Basic " + base64Encode(cfg.user + ":" + cfg.pass) + "\r\n";
        }
        req += "\r\n";
        if (!writeFullTimeout(fd, reinterpret_cast<const uint8_t*>(req.data()), req.size(), timeout_ms)) {
            close(fd);
            return -1;
        }
        std::string resp;
        resp.reserve(256);
        int64_t deadline = nowMs() + timeout_ms;
        while (resp.find("\r\n\r\n") == std::string::npos && resp.size() < 4096) {
            uint8_t ch = 0;
            int rem = static_cast<int>(deadline - nowMs());
            if (rem <= 0 || !readFullTimeout(fd, &ch, 1, rem)) { close(fd); return -1; }
            resp.push_back(static_cast<char>(ch));
        }
        if (resp.find(" 200") == std::string::npos) {
            close(fd);
            return -1;
        }
    }
    return fd;
}

void writeTunPacket(int tun_fd, std::mutex& tun_mu, const uint8_t* pkt, size_t len) {
    std::lock_guard<std::mutex> lk(tun_mu);
    (void)write(tun_fd, pkt, len);
}

void sendTcpSegment(int tun_fd, std::mutex& tun_mu,
                    uint32_t src_ip, uint16_t src_port,
                    uint32_t dst_ip, uint16_t dst_port,
                    uint32_t seq, uint32_t ack, uint8_t flags,
                    uint16_t window, const uint8_t* payload, size_t payload_len,
                    bool include_mss = false) {
    const size_t opt_len = include_mss ? 4 : 0;
    const size_t tcp_len = 20 + opt_len + payload_len;
    const size_t total_len = 20 + tcp_len;
    std::vector<uint8_t> pkt(total_len, 0);

    // IPv4 header
    pkt[0] = 0x45;
    writeBe16(pkt.data() + 2, static_cast<uint16_t>(total_len));
    pkt[6] = 0x40; // DF
    pkt[8] = 64;   // TTL
    pkt[9] = 6;    // TCP
    writeBe32(pkt.data() + 12, src_ip);
    writeBe32(pkt.data() + 16, dst_ip);
    writeBe16(pkt.data() + 10, checksum16(pkt.data(), 20));

    // TCP header
    uint8_t* tcp = pkt.data() + 20;
    writeBe16(tcp + 0, src_port);
    writeBe16(tcp + 2, dst_port);
    writeBe32(tcp + 4, seq);
    writeBe32(tcp + 8, ack);
    tcp[12] = static_cast<uint8_t>(((20 + opt_len) / 4) << 4);
    tcp[13] = flags;
    writeBe16(tcp + 14, window);
    if (include_mss) {
        tcp[20] = 2;
        tcp[21] = 4;
        writeBe16(tcp + 22, kMss);
    }
    if (payload && payload_len > 0) {
        memcpy(tcp + 20 + opt_len, payload, payload_len);
    }
    writeBe16(tcp + 16, transportChecksum(src_ip, dst_ip, 6, tcp, tcp_len));
    writeTunPacket(tun_fd, tun_mu, pkt.data(), pkt.size());
}

void sendUdpPacket(int tun_fd, std::mutex& tun_mu,
                   uint32_t src_ip, uint16_t src_port,
                   uint32_t dst_ip, uint16_t dst_port,
                   const uint8_t* payload, size_t payload_len) {
    const size_t udp_len = 8 + payload_len;
    const size_t total_len = 20 + udp_len;
    std::vector<uint8_t> pkt(total_len, 0);
    pkt[0] = 0x45;
    writeBe16(pkt.data() + 2, static_cast<uint16_t>(total_len));
    pkt[8] = 64;
    pkt[9] = 17; // UDP
    writeBe32(pkt.data() + 12, src_ip);
    writeBe32(pkt.data() + 16, dst_ip);
    writeBe16(pkt.data() + 10, checksum16(pkt.data(), 20));

    uint8_t* udp = pkt.data() + 20;
    writeBe16(udp + 0, src_port);
    writeBe16(udp + 2, dst_port);
    writeBe16(udp + 4, static_cast<uint16_t>(udp_len));
    if (payload && payload_len > 0) memcpy(udp + 8, payload, payload_len);
    uint16_t csum = transportChecksum(src_ip, dst_ip, 17, udp, udp_len);
    writeBe16(udp + 6, csum == 0 ? 0xFFFFu : csum);
    writeTunPacket(tun_fd, tun_mu, pkt.data(), pkt.size());
}

struct InFlightSeg {
    uint32_t seq;
    std::vector<uint8_t> data;
    int64_t sent_ms;
    int retries = 0;
};

struct TcpSession {
    FlowKey key;
    int up_fd = -1;
    uint32_t srv_seq = 0;
    uint32_t cli_ack = 0; // next expected byte from client
    uint32_t peer_ack = 0;
    uint32_t peer_win = 65535;
    bool established = false;
    bool fin_sent = false;
    bool closed = false;
    int64_t last_active = 0;
    std::deque<uint8_t> to_upstream;
    std::deque<InFlightSeg> unacked;

    ~TcpSession() {
        if (up_fd >= 0) close(up_fd);
    }
};

void handleDnsUdpAsync(int tun_fd, std::mutex* tun_mu, ProxyConfig cfg, JniProtector protector,
                       uint32_t cli_ip, uint16_t cli_port, uint32_t dns_ip, uint16_t dns_port,
                       std::vector<uint8_t> query) {
    if (query.size() < 12 || query.size() > 1200) return;
    // Tunnel DNS via TCP (RFC 1035) through upstream proxy to 1.1.1.1:53 (zero DNS leak).
    uint32_t upstream_dns = (1u << 24) | (1u << 16) | (1u << 8) | 1u; // 1.1.1.1
    int fd = connectUpstreamViaProxy(cfg, protector, upstream_dns, 53, 4500);
    if (fd >= 0) {
        uint8_t len_prefix[2];
        writeBe16(len_prefix, static_cast<uint16_t>(query.size()));
        bool ok = writeFullTimeout(fd, len_prefix, 2, 3000)
                && writeFullTimeout(fd, query.data(), query.size(), 3000);
        uint8_t resp_len_buf[2];
        if (ok && readFullTimeout(fd, resp_len_buf, 2, 4000)) {
            uint16_t rlen = readBe16(resp_len_buf);
            if (rlen >= 12 && rlen <= 1350) {
                std::vector<uint8_t> resp(rlen);
                if (readFullTimeout(fd, resp.data(), rlen, 4000)) {
                    sendUdpPacket(tun_fd, *tun_mu, dns_ip, dns_port, cli_ip, cli_port, resp.data(), resp.size());
                }
            }
        }
        close(fd);
        return;
    }
    // Fallback to protected direct UDP 1.1.1.1:53 if proxy rejects TCP:53.
    int ufd = socket(AF_INET, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (ufd < 0) return;
    if (protector.protectFd(ufd)) {
        struct sockaddr_in dst {};
        dst.sin_family = AF_INET;
        dst.sin_port = htons(53);
        dst.sin_addr.s_addr = htonl(upstream_dns);
        if (sendto(ufd, query.data(), query.size(), 0, reinterpret_cast<sockaddr*>(&dst), sizeof(dst)) > 0) {
            struct pollfd pfd { ufd, POLLIN, 0 };
            if (poll(&pfd, 1, 3000) > 0) {
                uint8_t buf[1350];
                ssize_t n = recv(ufd, buf, sizeof(buf), 0);
                if (n >= 12) {
                    sendUdpPacket(tun_fd, *tun_mu, dns_ip, dns_port, cli_ip, cli_port, buf, static_cast<size_t>(n));
                }
            }
        }
    }
    close(ufd);
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL
Java_app_contouros_home_GlitchVpnService_nativeStartTunnel(
        JNIEnv* env, jobject thiz, jint tun_fd,
        jstring j_host, jint proxy_port, jboolean is_http,
        jstring j_user, jstring j_pass) {
    gStopFlag.store(false);

    int wake_pipe[2] = { -1, -1 };
    if (pipe2(wake_pipe, O_NONBLOCK | O_CLOEXEC) != 0) {
        return -1;
    }
    {
        std::lock_guard<std::mutex> lk(gWakeMu);
        gWakeWriteFd = wake_pipe[1];
    }

    ProxyConfig cfg;
    const char* chost = env->GetStringUTFChars(j_host, nullptr);
    cfg.host = chost ? chost : "";
    if (chost) env->ReleaseStringUTFChars(j_host, chost);
    cfg.port = proxy_port;
    cfg.is_http = (is_http == JNI_TRUE);
    if (j_user) {
        const char* cu = env->GetStringUTFChars(j_user, nullptr);
        if (cu) { cfg.user = cu; env->ReleaseStringUTFChars(j_user, cu); }
    }
    if (j_pass) {
        const char* cp = env->GetStringUTFChars(j_pass, nullptr);
        if (cp) { cfg.pass = cp; env->ReleaseStringUTFChars(j_pass, cp); }
    }

    JavaVM* vm = nullptr;
    env->GetJavaVM(&vm);
    jclass cls = env->GetObjectClass(thiz);
    jmethodID mid = env->GetMethodID(cls, "protectSocket", "(I)Z");
    jobject global_svc = env->NewGlobalRef(thiz);
    JniProtector protector { vm, global_svc, mid };

    std::mutex tun_mu;
    std::mutex sess_mu;
    std::map<FlowKey, std::shared_ptr<TcpSession>> sessions;
    uint32_t isn_counter = static_cast<uint32_t>(nowMs() * 2654435761u);

    ALOGI("Tunnel started -> %s:%d (%s)", cfg.host.c_str(), cfg.port, cfg.is_http ? "HTTP" : "SOCKS5");

    std::vector<uint8_t> pkt_buf(2048);
    while (!gStopFlag.load()) {
        std::vector<struct pollfd> pfds;
        std::vector<std::shared_ptr<TcpSession>> poll_sess;
        pfds.push_back({ tun_fd, POLLIN, 0 });
        pfds.push_back({ wake_pipe[0], POLLIN, 0 });

        {
            std::lock_guard<std::mutex> lk(sess_mu);
            for (auto it = sessions.begin(); it != sessions.end(); ) {
                auto& s = it->second;
                if (s->closed || (nowMs() - s->last_active > kIdleTimeoutMs)) {
                    it = sessions.erase(it);
                    continue;
                }
                if (s->established && s->up_fd >= 0) {
                    short ev = 0;
                    if (s->unacked.size() < 12 && !s->fin_sent) ev |= POLLIN;
                    if (!s->to_upstream.empty()) ev |= POLLOUT;
                    if (ev != 0) {
                        pfds.push_back({ s->up_fd, ev, 0 });
                        poll_sess.push_back(s);
                    }
                }
                ++it;
            }
        }

        int ready = poll(pfds.data(), pfds.size(), 150);
        if (ready < 0) {
            if (errno == EINTR) continue;
            break;
        }
        if (pfds[1].revents & POLLIN) {
            break;
        }

        // 1. Read incoming packets from TUN
        if (pfds[0].revents & POLLIN) {
            for (int burst = 0; burst < 32; ++burst) {
                ssize_t n = read(tun_fd, pkt_buf.data(), pkt_buf.size());
                if (n <= 0) break;
                if (n < 20) continue;
                uint8_t ver = pkt_buf[0] >> 4;
                if (ver != 4) continue;
                size_t ihl = static_cast<size_t>(pkt_buf[0] & 0x0F) * 4;
                if (ihl < 20 || static_cast<size_t>(n) < ihl) continue;
                uint8_t proto = pkt_buf[9];
                uint32_t src_ip = readBe32(pkt_buf.data() + 12);
                uint32_t dst_ip = readBe32(pkt_buf.data() + 16);

                if (proto == 17 && static_cast<size_t>(n) >= ihl + 8) {
                    uint16_t src_port = readBe16(pkt_buf.data() + ihl);
                    uint16_t dst_port = readBe16(pkt_buf.data() + ihl + 2);
                    if (dst_port == 53) {
                        std::vector<uint8_t> query(pkt_buf.begin() + ihl + 8, pkt_buf.begin() + n);
                        std::thread(handleDnsUdpAsync, tun_fd, &tun_mu, cfg, protector,
                                    src_ip, src_port, dst_ip, dst_port, std::move(query)).detach();
                    }
                    continue;
                }

                if (proto == 6 && static_cast<size_t>(n) >= ihl + 20) {
                    const uint8_t* tcp = pkt_buf.data() + ihl;
                    size_t thl = static_cast<size_t>((tcp[12] >> 4) & 0x0F) * 4;
                    if (thl < 20 || static_cast<size_t>(n) < ihl + thl) continue;
                    uint16_t src_port = readBe16(tcp);
                    uint16_t dst_port = readBe16(tcp + 2);
                    uint32_t seq = readBe32(tcp + 4);
                    uint32_t ack = readBe32(tcp + 8);
                    uint8_t flags = tcp[13];
                    uint16_t win = readBe16(tcp + 14);
                    const uint8_t* payload = tcp + thl;
                    size_t payload_len = static_cast<size_t>(n) - ihl - thl;

                    FlowKey key { src_ip, src_port, dst_ip, dst_port };
                    std::shared_ptr<TcpSession> sess;
                    {
                        std::lock_guard<std::mutex> lk(sess_mu);
                        auto it = sessions.find(key);
                        if (it != sessions.end()) sess = it->second;
                    }

                    if ((flags & 0x04) != 0) { // RST
                        if (sess) sess->closed = true;
                        continue;
                    }
                    if ((flags & 0x02) != 0 && (flags & 0x10) == 0) { // SYN
                        if (sess) continue; // duplicate SYN
                        {
                            std::lock_guard<std::mutex> lk(sess_mu);
                            if (sessions.size() >= kMaxSessions) {
                                auto oldest = sessions.begin();
                                for (auto it = sessions.begin(); it != sessions.end(); ++it) {
                                    if (it->second->last_active < oldest->second->last_active) oldest = it;
                                }
                                sessions.erase(oldest);
                            }
                            sess = std::make_shared<TcpSession>();
                            sess->key = key;
                            sess->srv_seq = (isn_counter += 64000u);
                            sess->cli_ack = seq + 1;
                            sess->peer_ack = sess->srv_seq;
                            sess->peer_win = win ? win : 65535;
                            sess->last_active = nowMs();
                            sessions[key] = sess;
                        }
                        // Connect upstream proxy off the event loop so TUN reading never stalls!
                        std::thread([sess, cfg, protector, tun_fd, &tun_mu]() {
                            int ufd = connectUpstreamViaProxy(cfg, protector, sess->key.dst_ip, sess->key.dst_port, 6000);
                            if (ufd < 0 || gStopFlag.load() || sess->closed) {
                                if (ufd >= 0) close(ufd);
                                sess->closed = true;
                                sendTcpSegment(tun_fd, tun_mu, sess->key.dst_ip, sess->key.dst_port,
                                               sess->key.src_ip, sess->key.src_port,
                                               0, sess->cli_ack, 0x14 /* RST|ACK */, 0, nullptr, 0);
                                return;
                            }
                            sess->up_fd = ufd;
                            sess->established = true;
                            sess->last_active = nowMs();
                            sendTcpSegment(tun_fd, tun_mu, sess->key.dst_ip, sess->key.dst_port,
                                           sess->key.src_ip, sess->key.src_port,
                                           sess->srv_seq, sess->cli_ack, 0x12 /* SYN|ACK */,
                                           65535, nullptr, 0, true);
                            sess->srv_seq += 1;
                            sess->peer_ack = sess->srv_seq;
                            std::lock_guard<std::mutex> lk(gWakeMu);
                            // No wake write needed; poll times out in <=150ms.
                        }).detach();
                        continue;
                    }

                    if (!sess || !sess->established) continue;
                    sess->last_active = nowMs();
                    if (win > 0) sess->peer_win = win;

                    if ((flags & 0x10) != 0) { // ACK
                        sess->peer_ack = ack;
                        while (!sess->unacked.empty()) {
                            const auto& front = sess->unacked.front();
                            uint32_t seg_end = front.seq + static_cast<uint32_t>(front.data.size());
                            if (static_cast<int32_t>(ack - seg_end) >= 0) {
                                sess->unacked.pop_front();
                            } else {
                                break;
                            }
                        }
                    }

                    if (payload_len > 0) {
                        if (seq == sess->cli_ack) {
                            sess->to_upstream.insert(sess->to_upstream.end(), payload, payload + payload_len);
                            sess->cli_ack += static_cast<uint32_t>(payload_len);
                        }
                        sendTcpSegment(tun_fd, tun_mu, key.dst_ip, key.dst_port,
                                       key.src_ip, key.src_port,
                                       sess->srv_seq, sess->cli_ack, 0x10 /* ACK */,
                                       65535, nullptr, 0);
                    }

                    if ((flags & 0x01) != 0) { // FIN
                        if (seq + payload_len == sess->cli_ack) sess->cli_ack += 1;
                        sendTcpSegment(tun_fd, tun_mu, key.dst_ip, key.dst_port,
                                       key.src_ip, key.src_port,
                                       sess->srv_seq, sess->cli_ack, 0x11 /* FIN|ACK */,
                                       65535, nullptr, 0);
                        sess->closed = true;
                    }
                }
            }
        }

        // 2. Service upstream TCP sockets (read/write)
        for (size_t i = 0; i < poll_sess.size(); ++i) {
            auto& s = poll_sess[i];
            short rev = pfds[i + 2].revents;
            if (rev == 0 || s->closed || s->up_fd < 0) continue;

            if ((rev & POLLOUT) && !s->to_upstream.empty()) {
                uint8_t chunk[2048];
                size_t cnt = std::min(sizeof(chunk), s->to_upstream.size());
                for (size_t k = 0; k < cnt; ++k) chunk[k] = s->to_upstream[k];
                ssize_t w = send(s->up_fd, chunk, cnt, MSG_NOSIGNAL);
                if (w > 0) {
                    s->to_upstream.erase(s->to_upstream.begin(), s->to_upstream.begin() + w);
                    s->last_active = nowMs();
                } else if (w < 0 && errno != EAGAIN && errno != EWOULDBLOCK) {
                    s->closed = true;
                    continue;
                }
            }

            if (rev & (POLLIN | POLLHUP | POLLERR)) {
                uint8_t rbuf[kMss];
                ssize_t r = recv(s->up_fd, rbuf, sizeof(rbuf), 0);
                if (r > 0) {
                    s->last_active = nowMs();
                    uint32_t seg_seq = s->srv_seq;
                    s->srv_seq += static_cast<uint32_t>(r);
                    sendTcpSegment(tun_fd, tun_mu, s->key.dst_ip, s->key.dst_port,
                                   s->key.src_ip, s->key.src_port,
                                   seg_seq, s->cli_ack, 0x18 /* PSH|ACK */,
                                   65535, rbuf, static_cast<size_t>(r));
                    InFlightSeg seg;
                    seg.seq = seg_seq;
                    seg.data.assign(rbuf, rbuf + r);
                    seg.sent_ms = nowMs();
                    s->unacked.push_back(std::move(seg));
                } else if (r == 0 || (r < 0 && errno != EAGAIN && errno != EWOULDBLOCK)) {
                    if (!s->fin_sent) {
                        s->fin_sent = true;
                        sendTcpSegment(tun_fd, tun_mu, s->key.dst_ip, s->key.dst_port,
                                       s->key.src_ip, s->key.src_port,
                                       s->srv_seq, s->cli_ack, 0x11 /* FIN|ACK */,
                                       65535, nullptr, 0);
                        s->srv_seq += 1;
                    }
                    s->closed = true;
                }
            }
        }

        // 3. Retransmit any unacked TCP segments past RTO
        int64_t now = nowMs();
        {
            std::lock_guard<std::mutex> lk(sess_mu);
            for (auto& kv : sessions) {
                auto& s = kv.second;
                if (!s->established || s->closed || s->unacked.empty()) continue;
                auto& front = s->unacked.front();
                if (now - front.sent_ms >= kRtoMs) {
                    if (front.retries >= 4) {
                        s->closed = true;
                    } else {
                        front.retries++;
                        front.sent_ms = now;
                        sendTcpSegment(tun_fd, tun_mu, s->key.dst_ip, s->key.dst_port,
                                       s->key.src_ip, s->key.src_port,
                                       front.seq, s->cli_ack, 0x18,
                                       65535, front.data.data(), front.data.size());
                    }
                }
            }
        }
    }

    {
        std::lock_guard<std::mutex> lk(gWakeMu);
        gWakeWriteFd = -1;
    }
    close(wake_pipe[0]);
    close(wake_pipe[1]);
    env->DeleteGlobalRef(global_svc);
    ALOGI("Tunnel stopped");
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_app_contouros_home_GlitchVpnService_nativeStopTunnel(JNIEnv*, jobject) {
    gStopFlag.store(true);
    std::lock_guard<std::mutex> lk(gWakeMu);
    if (gWakeWriteFd >= 0) {
        uint8_t b = 1;
        (void)write(gWakeWriteFd, &b, 1);
    }
}
