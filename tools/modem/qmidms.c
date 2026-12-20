// Minimal QMI-over-QRTR client: query DMS (svc 2) / NAS etc. Prints raw TLVs.
// usage: qmidms <svc> <msgid_hex> [instance_index] [tlv_hex...]
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <stdint.h>
#include <unistd.h>
#include <errno.h>
#include <sys/socket.h>
#include <sys/time.h>

#ifndef AF_QIPCRTR
#define AF_QIPCRTR 42
#endif
struct sockaddr_qrtr { unsigned short sq_family; uint32_t sq_node; uint32_t sq_port; };
#define QRTR_PORT_CTRL 0xfffffffeu
#define QRTR_TYPE_NEW_SERVER 4
#define QRTR_TYPE_NEW_LOOKUP 10
struct ctrl { uint32_t cmd; uint32_t service, instance, node, port; };

int main(int argc, char **argv) {
    if (argc < 3) { fprintf(stderr, "usage: %s svc msgid_hex [inst_idx] [hex_tlvs]\n", argv[0]); return 1; }
    uint32_t svc = strtoul(argv[1], 0, 0);
    uint16_t msgid = strtoul(argv[2], 0, 16);
    int want = argc > 3 ? atoi(argv[3]) : 0;
    int s = socket(AF_QIPCRTR, SOCK_DGRAM, 0);
    if (s < 0) { perror("socket"); return 1; }
    struct sockaddr_qrtr me; socklen_t ml = sizeof(me);
    if (getsockname(s, (struct sockaddr *)&me, &ml) < 0) { perror("getsockname"); return 1; }
    struct timeval tv = {3, 0}; setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    struct ctrl lk = {QRTR_TYPE_NEW_LOOKUP, svc, 0, 0, 0};
    struct sockaddr_qrtr ctl = {AF_QIPCRTR, me.sq_node, QRTR_PORT_CTRL};
    if (sendto(s, &lk, sizeof(lk), 0, (struct sockaddr *)&ctl, sizeof(ctl)) < 0) { perror("lookup"); return 1; }
    uint32_t node = 0, port = 0; int idx = 0, found = 0;
    for (;;) {
        struct ctrl r; ssize_t n = recv(s, &r, sizeof(r), 0);
        if (n < (ssize_t)sizeof(r)) break;
        if (r.cmd != QRTR_TYPE_NEW_SERVER) continue;
        if (!r.service && !r.node && !r.port) break;
        printf("server svc=%u ver=%u inst=%u node=%u port=%u\n", r.service, r.instance & 0xff, r.instance >> 8, r.node, r.port);
        if (idx++ == want) { node = r.node; port = r.port; found = 1; }
    }
    if (!found) { fprintf(stderr, "service not found\n"); return 2; }
    uint8_t buf[2048]; size_t len = 7;
    if (argc > 4) for (int i = 4; i < argc; i++) {
        const char *h = argv[i];
        while (h[0] && h[1]) { unsigned v; sscanf(h, "%2x", &v); buf[len++] = v; h += 2; }
    }
    buf[0] = 0; buf[1] = 1; buf[2] = 0; buf[3] = msgid & 0xff; buf[4] = msgid >> 8;
    buf[5] = (len - 7) & 0xff; buf[6] = (len - 7) >> 8;
    struct sockaddr_qrtr dst = {AF_QIPCRTR, node, port};
    if (sendto(s, buf, len, 0, (struct sockaddr *)&dst, sizeof(dst)) < 0) { perror("send"); return 1; }
    for (int tries = 0; tries < 5; tries++) {
        ssize_t n = recv(s, buf, sizeof(buf), 0);
        if (n < 7) { perror("recv"); return 3; }
        uint16_t rid = buf[3] | buf[4] << 8;
        if (buf[0] != 2 || rid != msgid) continue;
        printf("resp msg=0x%04x len=%u\n", rid, buf[5] | buf[6] << 8);
        { size_t p = 7; while (p + 3 <= (size_t)n) { uint8_t t = buf[p]; uint16_t l = buf[p+1] | buf[p+2] << 8; p += 3;
            printf("  TLV 0x%02x len %u:", t, l); for (int i = 0; i < l && p + i < (size_t)n; i++) printf(" %02x", buf[p+i]); printf("\n"); p += l; } }
        if (getenv("QMI_FAST")) return 0;
        struct timeval tv2 = {4, 0}; setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, &tv2, sizeof(tv2));
        for (int k = 0; k < 40; k++) { ssize_t m = recv(s, buf, sizeof(buf), 0); if (m < 7) break;
            printf("ind type=%u msg=0x%04x len=%u\n", buf[0], buf[3] | buf[4] << 8, buf[5] | buf[6] << 8);
            size_t p = 7; while (p + 3 <= (size_t)m) { uint8_t t = buf[p]; uint16_t l = buf[p+1] | buf[p+2] << 8; p += 3;
              printf("  TLV 0x%02x len %u:", t, l); for (int i = 0; i < l && p + i < (size_t)m; i++) printf(" %02x", buf[p+i]);
              printf("   |"); for (int i = 0; i < l && p + i < (size_t)m; i++) putchar(buf[p+i] >= 32 && buf[p+i] < 127 ? buf[p+i] : '.'); printf("|\n"); p += l; } }
        return 0;
        size_t p = 7;
        while (p + 3 <= (size_t)n) {
            uint8_t t = buf[p]; uint16_t l = buf[p + 1] | buf[p + 2] << 8; p += 3;
            printf("  TLV 0x%02x len %u:", t, l);
            for (int i = 0; i < l && p + i < (size_t)n; i++) printf(" %02x", buf[p + i]);
            printf("\n"); p += l;
        }
        return 0;
    }
    return 4;
}
