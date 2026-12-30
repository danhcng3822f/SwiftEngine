#include "c_platform.h"

#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#ifdef __ANDROID__
#include <android/log.h>
#define SE_LOGI(fmt, ...) __android_log_print(ANDROID_LOG_INFO, "SwiftCore", fmt, ##__VA_ARGS__)
#define SE_LOGW(fmt, ...) __android_log_print(ANDROID_LOG_WARN, "SwiftCore", fmt, ##__VA_ARGS__)
#else
#define SE_LOGI(fmt, ...) fprintf(stdout, "[SwiftCore] " fmt "\n", ##__VA_ARGS__)
#define SE_LOGW(fmt, ...) fprintf(stderr, "[SwiftCore] " fmt "\n", ##__VA_ARGS__)
#endif

struct se_mutex {
    pthread_mutex_t lock;
};

se_mutex_t* se_mutex_create(void) {
    se_mutex_t* mtx = (se_mutex_t*)malloc(sizeof(se_mutex_t));
    if (mtx) {
        pthread_mutex_init(&mtx->lock, NULL);
    }
    return mtx;
}

void se_mutex_destroy(se_mutex_t* mtx) {
    if (mtx) {
        pthread_mutex_destroy(&mtx->lock);
        free(mtx);
    }
}

void se_mutex_lock(se_mutex_t* mtx) {
    if (mtx) {
        pthread_mutex_lock(&mtx->lock);
    }
}

void se_mutex_unlock(se_mutex_t* mtx) {
    if (mtx) {
        pthread_mutex_unlock(&mtx->lock);
    }
}

int32_t se_get_pid(void) {
    return (int32_t)getpid();
}

uint64_t se_monotonic_ms(void) {
    struct timespec ts;
    if (clock_gettime(CLOCK_MONOTONIC, &ts) != 0) {
        return 0;
    }
    return (uint64_t)ts.tv_sec * 1000ULL + (uint64_t)(ts.tv_nsec / 1000000ULL);
}

void se_disable_dumpable(void) {
    prctl(PR_SET_DUMPABLE, 0, 0, 0, 0);
}

static void xor_decode(const uint8_t* enc, size_t len, uint8_t key, char* out) {
    for (size_t i = 0; i < len; ++i) {
        out[i] = (char)(enc[i] ^ (uint8_t)(key + (uint8_t)(i * 7U)));
    }
    out[len] = '\0';
}

static bool contains_token_xor(const char* line, const uint8_t* enc, size_t len, uint8_t key) {
    char buf[48];
    if (len >= sizeof(buf)) {
        return false;
    }
    xor_decode(enc, len, key, buf);
    bool found = (strstr(line, buf) != NULL);
    memset(buf, 0, sizeof(buf));
    return found;
}

se_proc_audit_t se_scan_proc_environment(void) {
    se_proc_audit_t audit;
    audit.tracer_pid = 0;
    audit.threat_flags = 0;

    // Decodes "/proc/self/status"
    static const uint8_t kStatusPath[] = {
        0x7E, 0x28, 0x2D, 0x09, 0x0E, 0x5B, 0x08, 0xE7, 0xE5, 0xF6, 0xB8, 0xED,
        0xD1, 0xCD, 0xC7, 0xCF, 0xB2
    };
    char path_buf[32];
    xor_decode(kStatusPath, sizeof(kStatusPath), 0x51U, path_buf);

    FILE* fp = fopen(path_buf, "r");
    memset(path_buf, 0, sizeof(path_buf));
    if (fp) {
        char line[256];
        // Decodes "TracerPid:"
        static const uint8_t kTracerKey[] = {
            0x27, 0x08, 0xE0, 0xEB, 0xEA, 0xE4, 0xCD, 0xCD, 0xCF, 0x88
        };
        char tracer_prefix[16];
        xor_decode(kTracerKey, sizeof(kTracerKey), 0x73U, tracer_prefix);
        while (fgets(line, sizeof(line), fp)) {
            if (strncmp(line, tracer_prefix, sizeof(kTracerKey)) == 0) {
                audit.tracer_pid = atoi(line + sizeof(kTracerKey));
                if (audit.tracer_pid > 0) {
                    audit.threat_flags |= (1U << 0);
                }
                break;
            }
        }
        memset(tracer_prefix, 0, sizeof(tracer_prefix));
        fclose(fp);
    }

    // Decodes "/proc/self/maps"
    static const uint8_t kMapsPath[] = {
        0x1D, 0x49, 0x32, 0x28, 0x2D, 0x7A, 0x2F, 0x06, 0x06, 0x17, 0x57, 0x12,
        0xE7, 0xFD, 0xE7
    };
    xor_decode(kMapsPath, sizeof(kMapsPath), 0x32U, path_buf);

    FILE* maps = fopen(path_buf, "r");
    memset(path_buf, 0, sizeof(path_buf));
    if (maps) {
        // "frida"
        static const uint8_t kFrida[] = {0x22, 0x39, 0x3B, 0x3D, 0x01};
        // "substrate"
        static const uint8_t kSubstrate[] = {0x31, 0x3C, 0x32, 0x24, 0x2A, 0x17, 0x0D, 0x07, 0x1F};
        // "gadget"
        static const uint8_t kGadget[] = {0x23, 0x2A, 0x36, 0x3E, 0x05, 0x13};

        char line[512];
        while (fgets(line, sizeof(line), maps)) {
            if (contains_token_xor(line, kFrida, sizeof(kFrida), 0x44U)) {
                audit.threat_flags |= (1U << 1);
            }
            if (contains_token_xor(line, kSubstrate, sizeof(kSubstrate), 0x42U)) {
                audit.threat_flags |= (1U << 2);
            }
            if (contains_token_xor(line, kGadget, sizeof(kGadget), 0x44U)) {
                audit.threat_flags |= (1U << 3);
            }
        }
        fclose(maps);
    }

    return audit;
}

bool se_probe_local_port(uint16_t port) {
    int fd = socket(AF_INET, SOCK_STREAM, 0);
    if (fd < 0) {
        return false;
    }
    int flags = fcntl(fd, F_GETFL, 0);
    if (flags >= 0) {
        fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    }
    struct sockaddr_in addr;
    memset(&addr, 0, sizeof(addr));
    addr.sin_family = AF_INET;
    addr.sin_port = htons(port);
    addr.sin_addr.s_addr = htonl(INADDR_LOOPBACK);

    int rc = connect(fd, (struct sockaddr*)&addr, sizeof(addr));
    bool open_port = (rc == 0);
    if (rc < 0 && errno == EINPROGRESS) {
        fd_set wfds;
        FD_ZERO(&wfds);
        FD_SET(fd, &wfds);
        struct timeval tv;
        tv.tv_sec = 0;
        tv.tv_usec = 15000;
        if (select(fd + 1, NULL, &wfds, NULL, &tv) > 0) {
            int err = 0;
            socklen_t len = sizeof(err);
            if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &err, &len) == 0 && err == 0) {
                open_port = true;
            }
        }
    }
    close(fd);
    return open_port;
}

void se_log_info(const char* msg) {
    if (msg) {
        SE_LOGI("%s", msg);
    }
}

void se_log_warn(const char* msg) {
    if (msg) {
        SE_LOGW("%s", msg);
    }
}
