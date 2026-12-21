/*
 * nx733j_modemwd: modem RF bring-up watchdog for the Nubia Z70S Ultra (NX733J).
 *
 * On some boots the modem comes up with its RF stack not initialised: DMS operating mode stays
 * OFFLINE (0x03), the band capability is all zero and RIL gets RADIO_POWER error 70
 * (RF_HARDWARE_ISSUE). A modem-only restart (remoteproc stop/start) always recovers it.
 * This daemon checks the modem after boot and restarts it until RF is up (bounded attempts).
 *
 * Runs once per boot from odm/etc/init/nx733j-modemwd.rc.
 */
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

#define LOG_TAG "nx733j_modemwd"
#include <log/log.h>
#include <sys/system_properties.h>

#ifndef AF_QIPCRTR
#define AF_QIPCRTR 42
#endif
#define MSS_NAME "4080000.remoteproc-mss"
#define QMI_SVC_DMS 2
#define DMS_GET_OPERATING_MODE 0x2d
#define DMS_GET_BAND_CAPABILITY 0x45
#define QRTR_PORT_CTRL 0xfffffffeu
#define QRTR_TYPE_NEW_SERVER 4
#define QRTR_TYPE_NEW_LOOKUP 10

struct sockaddr_qrtr { unsigned short sq_family; uint32_t sq_node; uint32_t sq_port; };
struct qrtr_ctrl { uint32_t cmd, service, instance, node, port; };

static void logk(const char *fmt, ...) {
    char msg[256];
    va_list ap; va_start(ap, fmt); vsnprintf(msg, sizeof(msg), fmt, ap); va_end(ap);
    ALOGI("%s", msg);
    int fd = open("/dev/kmsg", O_WRONLY | O_CLOEXEC);
    if (fd >= 0) { dprintf(fd, "<6>" LOG_TAG ": %s\n", msg); close(fd); }
}

static double uptime(void) {
    struct timespec ts; clock_gettime(CLOCK_BOOTTIME, &ts);
    return ts.tv_sec + ts.tv_nsec / 1e9;
}

/* Send one QMI request to the first DMS server and return the response length, or -1. */
static int qmi_dms(uint16_t msgid, uint8_t *resp, size_t cap) {
    int s = socket(AF_QIPCRTR, SOCK_DGRAM | SOCK_CLOEXEC, 0);
    if (s < 0) return -1;
    struct sockaddr_qrtr me; socklen_t ml = sizeof(me);
    struct timeval tv = {2, 0};
    int ret = -1;
    if (getsockname(s, (struct sockaddr *)&me, &ml) < 0) goto out;
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    struct qrtr_ctrl lk = {QRTR_TYPE_NEW_LOOKUP, QMI_SVC_DMS, 0, 0, 0};
    struct sockaddr_qrtr ctl = {AF_QIPCRTR, me.sq_node, QRTR_PORT_CTRL};
    if (sendto(s, &lk, sizeof(lk), 0, (struct sockaddr *)&ctl, sizeof(ctl)) < 0) goto out;
    uint32_t node = 0, port = 0; int found = 0;
    for (;;) {
        struct qrtr_ctrl r; ssize_t n = recv(s, &r, sizeof(r), 0);
        if (n < (ssize_t)sizeof(r)) break;
        if (r.cmd != QRTR_TYPE_NEW_SERVER) continue;
        if (!r.service && !r.node && !r.port) break;
        if (!found) { node = r.node; port = r.port; found = 1; }
    }
    if (!found) goto out;
    static uint16_t txn = 1;
    uint8_t req[7] = {0, (uint8_t)(txn & 0xff), (uint8_t)(txn >> 8), (uint8_t)(msgid & 0xff), (uint8_t)(msgid >> 8), 0, 0};
    txn++;
    struct sockaddr_qrtr dst = {AF_QIPCRTR, node, port};
    if (sendto(s, req, sizeof(req), 0, (struct sockaddr *)&dst, sizeof(dst)) < 0) goto out;
    for (int i = 0; i < 5; i++) {
        ssize_t n = recv(s, resp, cap, 0);
        if (n < 7) break;
        if (resp[0] == 2 && (resp[3] | resp[4] << 8) == msgid) { ret = (int)n; break; }
    }
out:
    close(s);
    return ret;
}

static const uint8_t *tlv(const uint8_t *b, int n, uint8_t type, uint16_t *len) {
    int p = 7;
    while (p + 3 <= n) {
        uint8_t t = b[p]; uint16_t l = b[p + 1] | b[p + 2] << 8;
        if (p + 3 + l > n) break;
        if (t == type) { *len = l; return b + p + 3; }
        p += 3 + l;
    }
    return NULL;
}

/* -1: modem not reachable, 0: RF down (offline, no bands), 1: RF up */
static int rf_state(int *mode_out) {
    uint8_t b[512]; uint16_t l; const uint8_t *v;
    int n = qmi_dms(DMS_GET_OPERATING_MODE, b, sizeof(b));
    if (n < 0 || !(v = tlv(b, n, 0x01, &l)) || l < 1) return -1;
    int mode = v[0];
    if (mode_out) *mode_out = mode;
    n = qmi_dms(DMS_GET_BAND_CAPABILITY, b, sizeof(b));
    int bands = 0;
    if (n >= 0 && (v = tlv(b, n, 0x01, &l)) && l == 8)
        for (int i = 0; i < 8; i++) bands |= v[i];
    /* RF_HARDWARE_ISSUE signature: OFFLINE with no RF bands. RESETTING/SHUTTING_DOWN (right
     * after an SSR) or a missing band list are transient: report "not reachable" so the
     * caller keeps polling instead of declaring RF up. */
    if (mode == 0x03 && !bands) return 0;
    if (mode == 0x04 || mode == 0x05 || !bands) return -1;
    return 1;
}

static int find_mss(char *path, size_t cap) {
    DIR *d = opendir("/sys/class/remoteproc");
    if (!d) return -1;
    struct dirent *e; int ok = -1;
    while ((e = readdir(d))) {
        if (e->d_name[0] == '.') continue;
        char p[256], name[64] = {0};
        snprintf(p, sizeof(p), "/sys/class/remoteproc/%s/name", e->d_name);
        int fd = open(p, O_RDONLY | O_CLOEXEC);
        if (fd < 0) continue;
        ssize_t n = read(fd, name, sizeof(name) - 1); close(fd);
        if (n > 0 && !strncmp(name, MSS_NAME, strlen(MSS_NAME))) {
            snprintf(path, cap, "/sys/class/remoteproc/%s/state", e->d_name); ok = 0; break;
        }
    }
    closedir(d);
    return ok;
}

static int write_str(const char *path, const char *s) {
    int fd = open(path, O_WRONLY | O_CLOEXEC);
    if (fd < 0) return -errno;
    ssize_t n = write(fd, s, strlen(s)); int err = n < 0 ? -errno : 0; close(fd);
    return err;
}

/*
 * Opt-in boot-time modem diag capture (odm/etc/init/nx733j-modemdiag.rc, bootconfig
 * androidboot.nx733j_mdiag=11): once RF state is known, stop diag_mdlog. Keep the log of a
 * boot where RF failed (renamed to fail-<epoch>-<name>), drop it otherwise.
 */
#define DIAG_DIR "/data/vendor/modemdiag"
/* Tell init the RF verdict; odm/etc/init/nx733j-modemdiag.rc then stops the logger and runs
 * "nx733j_modemwd --clean ok|fail". */
static void finish_diag(int rf_failed) {
    char v[PROP_VALUE_MAX] = "";
    __system_property_get("ro.boot.nx733j_mdiag", v);
    if (strcmp(v, "11")) return;
    __system_property_set("vendor.nx733j.modemwd", rf_failed ? "fail" : "ok");
}

static int clean_diag(const char *verdict) {
    int keep = !strcmp(verdict, "fail");
    sleep(2); /* let the logger close its files */
    DIR *d = opendir(DIAG_DIR);
    if (!d) return 0;
    struct dirent *e;
    while ((e = readdir(d))) {
        if (strncmp(e->d_name, "diag_", 5)) continue;
        char p[512], q[512];
        snprintf(p, sizeof(p), DIAG_DIR "/%s", e->d_name);
        if (keep) {
            snprintf(q, sizeof(q), DIAG_DIR "/fail-%ld-%s", (long)time(NULL), e->d_name);
            rename(p, q);
        } else {
            unlink(p);
        }
    }
    closedir(d);
    if (keep) logk("kept boot modem diag log in " DIAG_DIR "/fail-*");
    return 0;
}

int main(int argc, char **argv) {
    if (argc > 2 && !strcmp(argv[1], "--clean")) return clean_diag(argv[2]);
    char state[256];
    if (find_mss(state, sizeof(state))) { logk("modem remoteproc not found"); return 0; }
    /* Give a normal boot time to settle: RF normally reports bands within a few seconds. */
    int mode = -1, st = -1;
    for (int i = 0; i < 30; i++) {
        st = rf_state(&mode);
        if (st == 1) { logk("RF up at %.1fs (mode 0x%02x), nothing to do", uptime(), mode); finish_diag(0); return 0; }
        sleep(1);
    }
    finish_diag(1);
    for (int attempt = 1; attempt <= 3; attempt++) {
        logk("RF down at %.1fs (state %d, mode 0x%02x): restarting modem, attempt %d", uptime(), st, mode, attempt);
        int e1 = write_str(state, "stop"), e2;
        sleep(2);
        e2 = write_str(state, "start");
        if (e1 || e2) logk("remoteproc write failed: stop=%d start=%d", e1, e2);
        for (int i = 0; i < 30; i++) {
            sleep(1);
            st = rf_state(&mode);
            if (st == 1) { logk("RF up after restart %d at %.1fs (mode 0x%02x)", attempt, uptime(), mode); return 0; }
        }
    }
    logk("RF still down after 3 modem restarts (mode 0x%02x)", mode);
    return 1;
}
