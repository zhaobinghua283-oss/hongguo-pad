// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback;

import com.hongguo.api.core.Sm3;
import com.hongguo.api.util.Crypto;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Portable v04.10.03 playback signing profile ("便携 V5").
 *
 * <p>Ported to Java from it00021hot/hongguo-desktop
 * {@code crates/hongguo-signer/src/portable_v5.rs} (GPL-3.0). This profile is what the
 * current mobile API accepts for the single-episode {@code /novel/player/video_model/v1/}
 * endpoint after the 2026-12-16 upstream change, where the older V5 ladder started returning
 * HTTP 200 with an empty body.
 *
 * <p>All arithmetic is unsigned 32-bit ({@link Integer#toUnsignedLong(int)} / masking) to match
 * the Rust implementation. The signer is pure: it takes the final query (without ts/_rticket),
 * the raw JSON body and a millisecond clock.
 */
public final class PortableV5 {
    private PortableV5() {}

    private static final byte[] MAGIC = Crypto.unhex("2d4b4fca49750d433fb5ae2c226dcc56");
    private static final byte[] MATERIAL = Crypto.unhex(
            "b23c2a470a20d105dc3f8c4438f8272ed46d6c89ffdcdedd5108698d26e9489d");
    private static final String CONFIG = "646637794";
    private static final String SDK = "v04.10.03-ml-android";
    private static final long SDK_CODE = 0x040a0300L;

    /** Version pair used by the 2026-12-16 portable profile (7.3.9.32). */
    public static final String VERSION_CODE = "73932";
    public static final String VERSION_NAME = "7.3.9.32";
    public static final String USER_AGENT =
            "com.phoenix.read/73932 (Linux; U; Android 16; zh_CN; 25053RT47C; "
                    + "Build/BP2A.250605.031.A3; Cronet/TTNetVersion:04657795 2026-01-23 "
                    + "QuicVersion:c67e9834 2025-09-08)";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final java.util.concurrent.atomic.AtomicInteger COUNTER =
            new java.util.concurrent.atomic.AtomicInteger(0);

    public static final class Signed {
        public final String url;
        public final Map<String, String> headers;

        Signed(String url, Map<String, String> headers) {
            this.url = url;
            this.headers = headers;
        }
    }

    /** Ordered device parameters for the portable profile; caller adds iid/device_id/cdid. */
    public static LinkedHashMap<String, String> deviceQuery(String deviceId, String iid, String cdid) {
        LinkedHashMap<String, String> q = new LinkedHashMap<>();
        q.put("ac", "wifi");
        q.put("channel", "update_64");
        q.put("aid", "8662");
        q.put("app_name", "novelread");
        q.put("version_code", VERSION_CODE);
        q.put("version_name", VERSION_NAME);
        q.put("device_platform", "android");
        q.put("os", "android");
        q.put("ssmix", "a");
        q.put("device_type", "25053RT47C");
        q.put("device_brand", "Redmi");
        q.put("language", "zh");
        q.put("os_api", "36");
        q.put("os_version", "16");
        q.put("manifest_version_code", VERSION_CODE);
        q.put("resolution", "1280*2772");
        q.put("dpi", "520");
        q.put("update_version_code", VERSION_CODE);
        q.put("host_abi", "arm64-v8a");
        q.put("dragon_device_type", "phone");
        q.put("pv_player", VERSION_CODE);
        q.put("compliance_status", "0");
        q.put("need_personal_recommend", "1");
        q.put("player_so_load", "1");
        q.put("is_android_pad_screen", "0");
        q.put("iid", iid);
        q.put("device_id", deviceId);
        q.put("cdid", cdid);
        return q;
    }

    /**
     * Signs one request. {@code query} is the ordered parameter list without {@code ts} or
     * {@code _rticket}; the returned URL is exactly what must be sent.
     */
    public static Signed sign(String base, List<Map.Entry<String, String>> query, byte[] body,
                              long nowMs, String deviceId) {
        long[] entropy = {
                RANDOM.nextInt() & 0x7fffffffL, RANDOM.nextInt() & 0x7fffffffL,
                RANDOM.nextInt() & 0x7fffffffL, RANDOM.nextInt() & 0x7fffffffL,
                RANDOM.nextInt() & 0x7fffffffL,
        };
        return signWithEntropy(base, query, body, nowMs, deviceId, entropy);
    }

    /** Deterministic entry point for cross-implementation vector tests. */
    static Signed signWithEntropy(String base, List<Map.Entry<String, String>> query, byte[] body,
                                  long nowMs, String deviceId, long[] entropy) {
        return signWithEntropy(base, query, body, nowMs, deviceId, entropy, COUNTER.incrementAndGet() & 0xffffffffL);
    }

    public static Signed signWithEntropy(String base, List<Map.Entry<String, String>> query, byte[] body,
                                         long nowMs, String deviceId, long[] entropy, long counter) {
        if (deviceId == null || deviceId.length() < 10 || deviceId.length() > 24
                || !deviceId.matches("[1-9][0-9]+")) throw new IllegalArgumentException("invalid device_id");
        StringBuilder prefix = new StringBuilder();
        for (Map.Entry<String, String> e : query) {
            if (prefix.length() > 0) prefix.append('&');
            prefix.append(encode(e.getKey())).append('=').append(encode(e.getValue()));
        }
        long epoch = (nowMs / 1000L) & 0xffffffffL;
        byte[] m = Crypto.md5(body);
        String baseQuery = prefix + "&ts=" + epoch;
        String finalQuery = "";
        byte[] q = new byte[32];
        long selector = 0;
        long ticket = 0;
        for (int offset = 0; offset < 32; offset++) {
            long t = nowMs + offset;
            String candidate = baseQuery + "&_rticket=" + t;
            byte[] digest = Sm3.hash(candidate);
            long state = mix(539_167_016L, digest);
            state = mix(state, m);
            state = mix(state, le32(epoch));
            selector = state & 15L;
            if (selector % 3 != 1) {
                finalQuery = candidate;
                q = digest;
                ticket = t;
                break;
            }
        }
        if (finalQuery.isEmpty()) throw new IllegalStateException("unable to tune ticket");
        byte[] head = (selector % 3 == 0) ? shaHead(q, m, epoch, selector) : md5Head(q, m, epoch, selector);
        long checksum = rawChecksum(head, 539_100_192L, 8);
        checksum = (checksum & ~4L & ~32L) ^ 0x01000000L;
        byte[] digest = new byte[20];
        System.arraycopy(head, 0, digest, 0, 16);
        System.arraycopy(le32(checksum), 0, digest, 16, 4);

        long r1 = entropy[0], r2 = entropy[1], nonce = entropy[2];
        long gorgonRandom = entropy[3], heliosRandom = entropy[4];
        byte[] p = proto(digest, q, r1, epoch, deviceId, counter);
        String medusa = medusa(finalQuery, q, m, digest, p, r2, nonce, epoch);
        String gorgon = gorgon(finalQuery, m, epoch, gorgonRandom);
        String helios = helios(epoch, heliosRandom);

        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("x-khronos", Long.toString(epoch));
        headers.put("x-ladon", Base64.getEncoder().encodeToString(be32(epoch)));
        headers.put("x-argus", Base64.getEncoder().encodeToString(le32(epoch)));
        headers.put("x-helios", helios);
        headers.put("x-gorgon", gorgon);
        headers.put("x-medusa", medusa);
        headers.put("x-ss-stub", Crypto.hexUpper(m));
        headers.put("x-ss-req-ticket", Long.toString(ticket));
        return new Signed(base + "?" + finalQuery, headers);
    }

    // ---------------- primitives ----------------

    private static long u32(long v) { return v & 0xffffffffL; }

    private static int u8(long v) { return (int) (v & 255L); }

    private static byte[] le32(long value) {
        return new byte[]{(byte) value, (byte) (value >>> 8), (byte) (value >>> 16), (byte) (value >>> 24)};
    }

    private static byte[] be32(long value) {
        return new byte[]{(byte) (value >>> 24), (byte) (value >>> 16), (byte) (value >>> 8), (byte) value};
    }

    private static int read32le(byte[] d, int at) {
        return (d[at] & 255) | ((d[at + 1] & 255) << 8) | ((d[at + 2] & 255) << 16) | ((d[at + 3] & 255) << 24);
    }

    private static long read64le(byte[] d, int at) {
        long v = 0;
        for (int i = 7; i >= 0; i--) v = (v << 8) | (d[at + i] & 255L);
        return v;
    }

    private static long rol(long v, int n) {
        n &= 31;
        v = u32(v);
        return n == 0 ? v : u32((v << n) | (v >>> (32 - n)));
    }

    private static long ror(long v, int n) {
        n &= 31;
        v = u32(v);
        return n == 0 ? v : u32((v >>> n) | (v << (32 - n)));
    }

    private static long ror64(long v, int n) {
        n &= 63;
        if (n == 0) return v;
        return (v >>> n) | (v << (64 - n));
    }

    private static int reverseBits(int v) {
        int r = 0;
        for (int i = 0; i < 8; i++) r = (r << 1) | ((v >> i) & 1);
        return r;
    }

    private static long mix(long state, byte[] data) {
        for (int i = 0; i < data.length; i++) {
            long b = data[i] & 255L;
            if ((i & 1) == 0) state = u32((state >>> 4) ^ state ^ u32(state << 6) ^ b);
            else state = u32(~u32((state >>> 7) ^ state ^ u32(state << 12) ^ b));
        }
        return u32(state);
    }

    private static long rawChecksum(byte[] data, long e, int count) {
        e = u32(e);
        for (int i = 0; i < Math.min(count, data.length); i++) {
            long n = (i & 1) == 0 ? u32((e >>> 3) ^ e) : u32((e >>> 5) ^ e);
            long d = data[i] & 255L;
            if ((i & 1) == 0) e = u32(d ^ u32(e << 7) ^ n);
            else e = u32(~u32(d | u32(e << 11))) ^ n;
            e = u32(e);
        }
        return u32(e);
    }

    // ---------------- digest heads ----------------

    private static byte[] shaHead(byte[] q, byte[] m, long epoch, long selector) {
        int profile = (int) (selector / 3);
        long seed = u32(PortableV5Tables.SHA_SEEDS[profile]);
        int f = (int) ((seed + epoch + 1) & 255);
        long h = u32(seed + epoch);
        long[] x = new long[64];
        for (int i = 0; i < 64; i++) x[i] = ror(PortableV5Tables.SHA_X[i], f & 31);
        int y = (int) ((h + 2) & 7);
        int[] mask = new int[4];
        for (int i = 0; i < 4; i++) mask[i] = (int) ((((PortableV5Tables.SHA_MASK[i] | (PortableV5Tables.SHA_MASK[i] << 8)) >>> y) & 255));
        byte[] input = new byte[64];
        System.arraycopy(q, 0, input, 0, q.length);
        System.arraycopy(m, 0, input, 32, 16);
        System.arraycopy(le32(epoch), 0, input, 48, 4);
        for (int i = 0; i < 4; i++) input[52 + i] = (byte) mask[i];
        input[62] = 1;
        input[63] = (byte) 0xa0;
        long[] words = new long[128];
        for (int i = 0; i < 16; i++) words[i] = read32be(input, i * 4) & 0xffffffffL;
        long g = words[0];
        for (int k = 0; k < 112; k++) {
            long t = words[k + 1], b = words[k + 14];
            long a = u32(rol(t, 14) ^ rol(t, 25) ^ (t >>> 3));
            long d = u32(rol(b, 13) ^ rol(b, 15) ^ (b >>> 10));
            words[16 + k] = u32(g + words[k + 9] + a + d);
            g = t;
        }
        long[] v = new long[8];
        for (int i = 0; i < 8; i++) v[i] = ror(PortableV5Tables.SHA_V[i], (int) (h & 31));
        int[] s = PortableV5Tables.SHA_SCHEDULES[profile];
        long[] r = v.clone();
        for (int k = 0; k < s[0]; k++) {
            long t = u32(seed + k);
            long b = words[(int) (t & 127)];
            long a = u32(((r[s[3]] ^ r[s[4]]) & r[s[1]]) ^ r[s[3]]);
            long d = u32(rol(r[s[1]], 26) ^ rol(r[s[1]], 21) ^ rol(r[s[1]], 7));
            long w = u32(b + a + d + x[(int) (t & 63)] + r[s[5]]);
            long hh = u32(rol(r[s[2]], 30) ^ rol(r[s[2]], 19) ^ rol(r[s[2]], 10));
            long o = u32((r[s[2]] & r[s[6]]) | ((r[s[2]] | r[s[6]]) & r[s[7]]));
            long p = u32(hh + o);
            long qv = r[s[9]];
            long last = r[7];
            System.arraycopy(r, 0, r, 1, 7);
            r[0] = last;
            r[s[10]] = u32(p + w);
            r[s[8]] = u32(qv + w);
        }
        byte[] block = new byte[32];
        for (int i = 0; i < 8; i++) System.arraycopy(be32(u32(r[i] + v[i])), 0, block, i * 4, 4);
        byte[] out = new byte[16];
        for (int i = 0; i < 16; i++) out[i] = (byte) (block[i] ^ block[i + 16]);
        return out;
    }

    private static long read32be(byte[] d, int at) {
        return ((long) (d[at] & 255) << 24) | ((d[at + 1] & 255) << 16) | ((d[at + 2] & 255) << 8) | (d[at + 3] & 255);
    }

    private static long md5Step(int round, long e, long t, long n, long i, long word, int shift, long constant) {
        long f;
        if (round == 0) f = u32((t & n) | ((~t) & i));
        else if (round == 1) f = u32((t & i) | (n & ~i));
        else if (round == 2) f = u32(t ^ n ^ i);
        else f = u32(n ^ (t | ~i));
        long sum = u32(e + f + word + constant);
        return u32(t + rol(sum, shift));
    }

    private static byte[] md5Head(byte[] q, byte[] m, long epoch, long selector) {
        long mapped = (selector & 13) * 86;
        int profile = (int) (((mapped >> 15) & 255) + ((mapped >> 8) & 255)) & 255;
        long seed = u32(PortableV5Tables.MD5_SEEDS[profile]);
        int s = (int) ((seed + epoch + 1) & 255);
        long e = u32(seed + epoch);
        int f = (int) ((e + 5) & 7);
        byte[] data = new byte[64];
        System.arraycopy(q, 0, data, 0, q.length);
        System.arraycopy(m, 0, data, 32, 16);
        System.arraycopy(le32(epoch), 0, data, 48, 4);
        for (int i = 0; i < 8; i++) data[52 + i] = (byte) (((PortableV5Tables.MD5_MASK[i] | (PortableV5Tables.MD5_MASK[i] << 8)) >>> f) & 255);
        data[60] = (byte) 0xa0;
        data[61] = 1;
        long[] constants = new long[64];
        for (int i = 0; i < 64; i++) constants[i] = ror(PortableV5Tables.MD5_OI[i], s & 31);
        long[] initial = new long[4];
        for (int i = 0; i < 4; i++) initial[i] = ror(PortableV5Tables.MD5_INITIAL[i], (int) (e & 31));
        long[] finals = new long[4];
        for (int i = 0; i < 4; i++) finals[i] = ror(PortableV5Tables.MD5_FINAL[i], (int) ((e + 6) & 255 & 31));
        long[] words = new long[16];
        for (int i = 0; i < 16; i++) words[i] = read32le(data, i * 4) & 0xffffffffL;
        long u = initial[0], v = initial[1], h = initial[2], d = initial[3];
        int[] table = PortableV5Tables.MD5_TABLES[profile];
        for (int round = 0; round < 4; round++) {
            for (int g = 0; g < 16; g++) {
                int idx = round * 16 + g;
                long word = words[table[idx]];
                int sh = PortableV5Tables.MD5_SHIFTS[round][g];
                long c = constants[idx];
                switch (g & 3) {
                    case 0: u = md5Step(round, u, v, h, d, word, sh, c); break;
                    case 1: d = md5Step(round, d, u, v, h, word, sh, c); break;
                    case 2: h = md5Step(round, h, d, u, v, word, sh, c); break;
                    default: v = md5Step(round, v, h, d, u, word, sh, c);
                }
            }
        }
        byte[] out = new byte[16];
        long[] vals = {
                u32(u32(initial[0] + u) ^ finals[0]),
                u32(u32(initial[1] + v) ^ finals[1]),
                u32(u32(initial[2] + h) ^ finals[2]),
                u32(u32(initial[3] + d) ^ finals[3]),
        };
        for (int i = 0; i < 4; i++) System.arraycopy(le32(vals[i]), 0, out, i * 4, 4);
        return out;
    }

    // ---------------- protobuf envelope ----------------

    private static void putVarint(ByteArrayOutputStream out, long v) {
        while ((v & ~0x7fL) != 0) {
            out.write((int) ((v & 0x7fL) | 0x80L));
            v >>>= 7;
        }
        out.write((int) v);
    }

    private static void putSint(ByteArrayOutputStream out, int field, long value) {
        putVarint(out, ((long) field) << 3);
        putVarint(out, ((value << 1) ^ (value >> 63)));
    }

    private static void putBytes(ByteArrayOutputStream out, int field, byte[] value) {
        putVarint(out, (((long) field) << 3) | 2L);
        putVarint(out, value.length);
        out.write(value, 0, value.length);
    }

    private static byte[] proto(byte[] digest, byte[] query, long nonce, long epoch, String device, long counter) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        putBytes(out, 1, MAGIC);
        putSint(out, 2, 5);
        putSint(out, 3, nonce);
        putBytes(out, 4, "8662".getBytes(StandardCharsets.US_ASCII));
        putBytes(out, 5, device.getBytes(StandardCharsets.US_ASCII));
        putBytes(out, 6, CONFIG.getBytes(StandardCharsets.US_ASCII));
        putBytes(out, 8, SDK.getBytes(StandardCharsets.US_ASCII));
        putSint(out, 9, SDK_CODE);
        putBytes(out, 10, new byte[8]);
        putSint(out, 12, epoch);
        putBytes(out, 13, digest);
        byte[] q6 = new byte[6];
        System.arraycopy(query, 0, q6, 0, 6);
        putBytes(out, 14, q6);
        ByteArrayOutputStream state = new ByteArrayOutputStream();
        putSint(state, 1, counter);
        for (int field : new int[]{2, 3, 5}) putSint(state, field, 694367);
        putBytes(out, 15, state.toByteArray());
        putSint(out, 17, epoch);
        return out.toByteArray();
    }

    private static byte[] extract(byte[] data) {
        byte[] out = new byte[31];
        int index = 0;
        int words = data.length / 8;
        for (int[] mapping : PortableV5Tables.PLANES) {
            for (int word = 0; word < words; word++) {
                int value = 0;
                for (int d = 0; d < 8; d++) {
                    int bit = mapping[d];
                    value |= ((data[word * 8 + bit / 8] >> (bit & 7)) & 1) << d;
                }
                out[index++] = (byte) value;
                if (index == 31) return out;
            }
        }
        return out;
    }

    private static byte[] embed(byte[] data, byte[] coded) {
        byte[] out = data.clone();
        int index = 0;
        int words = data.length / 8;
        outer:
        for (int[] mapping : PortableV5Tables.PLANES) {
            for (int word = 0; word < words; word++) {
                for (int d = 0; d < 8; d++) {
                    int bit = mapping[d];
                    int at = word * 8 + bit / 8;
                    int mask = 1 << (bit & 7);
                    int value = ((coded[index] >> d) & 1) * mask;
                    out[at] = (byte) ((out[at] & ~mask) | value);
                }
                index++;
                if (index == 31) break outer;
            }
        }
        return out;
    }

    // ---------------- cipher ----------------

    private static byte[] expand(byte[] key, byte[] sbox, long scalar) {
        byte[] out = new byte[48];
        for (int i = 0; i < 16; i++) out[i] = (byte) (key[i] ^ (byte) ((scalar >>> ((i % 4) * 8)) & 255));
        int counter = 8;
        for (int word = 4; word < 12; word++) {
            int p = 4 * (word - 1);
            int a = out[p] & 255, b = out[p + 1] & 255, c = out[p + 2] & 255, d = out[p + 3] & 255;
            if (word % 4 == 0) {
                int oa = a, ob = b, oc = c, od = d;
                a = (int) ((scalar >>> (counter & 24)) & 255) ^ (sbox[ob] & 255);
                b = sbox[oc] & 255;
                c = sbox[od] & 255;
                d = sbox[oa] & 255;
            }
            counter += 2;
            out[p + 4] = (byte) (a ^ out[p - 12]);
            out[p + 5] = (byte) (b ^ out[p - 11]);
            out[p + 6] = (byte) (c ^ out[p - 10]);
            out[p + 7] = (byte) (d ^ out[p - 9]);
        }
        return out;
    }

    private static int xtime(int v) {
        return ((v << 1) ^ ((v & 128) != 0 ? 27 : 0)) & 255;
    }

    private static void addKey(int[] state, byte[] expanded, int[] perm, int start) {
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) state[r * 4 + c] ^= expanded[(start + r) * 4 + perm[c]] & 255;
    }

    private static byte[] block(byte[] data, byte[] key, int profile) {
        byte[] sbox = Crypto.unhex(PortableV5Tables.CIPHER_SBOX[profile]);
        byte[] expanded = expand(key, sbox, u32(PortableV5Tables.CIPHER_SCALARS[profile]));
        int[] perm = PortableV5Tables.CIPHER_PERM[profile];
        int[] shift = PortableV5Tables.CIPHER_SHIFT[profile];
        int[] state = new int[16];
        for (int i = 0; i < 16; i++) state[i] = data[i] & 255;
        addKey(state, expanded, perm, 0);
        for (int round = 1; round <= 2; round++) {
            int[] next = new int[16];
            for (int i = 0; i < 16; i++) next[i] = sbox[state[shift[i]]] & 255;
            state = next;
            if (round == 1) {
                int[] mixed = new int[16];
                for (int i = 0; i < 16; i++) mixed[i] = state[(i / 4) * 4 + perm[i % 4]];
                state = mixed;
                for (int c = 0; c < 4; c++) {
                    int total = state[c] ^ state[4 + c] ^ state[8 + c] ^ state[12 + c];
                    int first = state[c];
                    for (int r = 0; r < 3; r++) state[r * 4 + c] ^= total ^ xtime(state[r * 4 + c] ^ state[(r + 1) * 4 + c]);
                    state[12 + c] ^= total ^ xtime(state[12 + c] ^ first);
                }
            }
            addKey(state, expanded, perm, round * 4);
        }
        byte[] out = new byte[16];
        for (int r = 0; r < 4; r++) for (int c = 0; c < 4; c++) out[r * 4 + c] = (byte) (state[r * 4 + c] ^ (expanded[(4 + r) * 4 + c] & 255));
        return out;
    }

    private static byte[] cipher(byte[] data, byte[] key, byte[] iv, int profile) {
        int pad = 16 - (data.length % 16);
        byte[] input = new byte[data.length + pad];
        System.arraycopy(data, 0, input, 0, data.length);
        for (int i = data.length; i < input.length; i++) input[i] = (byte) pad;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] prev = iv.clone();
        for (int off = 0; off < input.length; off += 16) {
            byte[] b = new byte[16];
            for (int i = 0; i < 16; i++) b[i] = (byte) (input[off + i] ^ prev[i]);
            prev = block(b, key, profile);
            out.write(prev, 0, 16);
        }
        return out.toByteArray();
    }

    // ---------------- obfuscation ----------------

    private static byte[] xmxor(byte[] data, byte[] key) {
        int n = data.length;
        byte[] encoded = new byte[n];
        for (int i = 0; i < n; i++) {
            int at = (i * 4) & 28;
            int d0 = key[at] & 255, d1 = key[at + 1] & 255;
            int d2 = ((((data[i] & 255) << 4) | ((data[i] & 255) >> 4)) & 255) + d0;
            d2 = (~d2 & 255) ^ d1;
            d2 = ((d2 << 3) | (d2 >> 5)) & 255;
            d2 = (d2 + d1) & 255;
            d2 ^= d0;
            encoded[n - i - 1] = (byte) (~d2 & 255);
        }
        int last = (encoded[n - 1] & 255) ^ (encoded[n - 2] & 255);
        int first = encoded[0] & 255;
        encoded[0] = (byte) (((~last & 255) + first) & 255);
        encoded[1] = (byte) ((((encoded[0] & 255) ^ (encoded[n - 1] & 255) ^ 254) + (encoded[1] & 255)) & 255);
        int shifted = (((encoded[1] & 255) << 3) | ((encoded[1] & 255) >> 5)) & 255;
        int fix2 = ((last - first) & 255) ^ (shifted ^ 2);
        encoded[2] = (byte) ((encoded[2] + fix2) & 255);
        for (int i = 0; i < Math.max(0, n - 4); i++) {
            int sh = (((encoded[i + 2] & 255) << 3) | ((encoded[i + 2] & 255) >> 5)) & 255;
            int temp = sh ^ (encoded[i + 1] & 255) ^ ((i + 3) & 255);
            encoded[i + 3] = (byte) (((~temp & 255) + (encoded[i + 3] & 255)) & 255);
        }
        encoded[n - 1] ^= encoded[n - 2];
        int sum = 0;
        for (int i = 1; i < n; i++) sum = (sum + (encoded[i] & 255)) & 255;
        encoded[0] = (byte) (((encoded[0] & 255) ^ (encoded[1] & 255)) + sum);
        return encoded;
    }

    private static String medusa(String query, byte[] q, byte[] m, byte[] digest, byte[] p,
                                 long nonce, long r2, long epoch) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        stream.write(MATERIAL, 0, MATERIAL.length);
        byte[] n4 = le32(nonce);
        stream.write(n4, 0, 4);
        stream.write(MATERIAL, 0, MATERIAL.length);
        byte[] hash = Sm3.hash(stream.toByteArray());
        long high = (nonce >>> 16) & 255;
        long keyVal = u32(~u32(((high << 11) | (nonce >>> 24)) ^ (high >>> 5) ^ high));
        byte[] key = le32(keyVal);
        byte[] mixed = new byte[8 + p.length];
        System.arraycopy(xmxor(p, hash), 0, mixed, 8, p.length);
        reverse(mixed);
        for (int i = 0; i < mixed.length; i++) mixed[i] ^= key[3 - (i & 3)];
        long flags = u32(((q[0] & 63L) << 14) | 0x18000001L | ((digest[0] & 63L) << 8));
        ByteArrayOutputStream dataOut = new ByteArrayOutputStream();
        dataOut.write((int) (rawChecksum(MATERIAL, 0, MATERIAL.length) & 255));
        dataOut.write(le32(r2), 0, 4);
        dataOut.write(le32(flags), 0, 4);
        dataOut.write(mixed, 0, mixed.length);
        dataOut.write((int) ((nonce >>> 16) & 255));
        dataOut.write((int) ((nonce >>> 24) & 255));
        byte[] data = dataOut.toByteArray();
        byte[] extracted = extract(data);
        byte[] coded = cipher(extracted, Crypto.md5(slice(MATERIAL, 0, 16)), Crypto.md5(slice(MATERIAL, 16, 16)), (int) (epoch & 3));
        byte[] header = new byte[20];
        header[0] = 5;
        System.arraycopy(MAGIC, 0, header, 4, MAGIC.length);
        for (int off = 0; off < 20; off += 4) {
            long v = (read32le(header, off) & 0xffffffffL) ^ epoch;
            System.arraycopy(le32(v), 0, header, off, 4);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(header, 0, 20);
        out.write((int) (nonce & 255));
        out.write((int) ((nonce >>> 8) & 255));
        out.write(0);
        out.write(coded.length - 31);
        out.write(coded, 31, coded.length - 31);
        byte[] embedded = embed(data, coded);
        out.write(embedded, 0, embedded.length);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static void reverse(byte[] data) {
        for (int i = 0, j = data.length - 1; i < j; i++, j--) {
            byte t = data[i];
            data[i] = data[j];
            data[j] = t;
        }
    }

    private static byte[] slice(byte[] data, int from, int len) {
        byte[] out = new byte[len];
        System.arraycopy(data, from, out, 0, len);
        return out;
    }

    private static String gorgon(String query, byte[] m, long epoch, long rand) {
        byte[] q = Crypto.md5(query.getBytes(StandardCharsets.UTF_8));
        byte[] input = new byte[20];
        System.arraycopy(q, 0, input, 0, 4);
        System.arraycopy(m, 0, input, 4, 4);
        System.arraycopy(le32(SDK_CODE), 0, input, 12, 4);
        System.arraycopy(be32(epoch), 0, input, 16, 4);
        int[] key = {74, 64, 22, (int) ((rand >>> 8) & 255), 71, 108, 1, (int) (rand & 255)};
        int[] state = new int[256];
        for (int i = 0; i < 256; i++) state[i] = i;
        int j = 0;
        for (int i = 0; i < 256; i++) {
            j = (j + state[i] + key[i % 8]) & 255;
            int t = state[i];
            state[i] = state[j];
            state[j] = t;
        }
        byte[] transformed = new byte[20];
        int cursor = 0;
        j = 0;
        for (int i = 0; i < 20; i++) {
            cursor += 1;
            j = (j + state[cursor]) & 255;
            int c = state[j & 255];
            state[cursor] = c;
            transformed[i] = (byte) ((input[i] & 255) ^ state[(c * 2) & 255]);
        }
        for (int i = 0; i < 20; i++) {
            int byteV = transformed[i] & 255;
            int rotated = ((byteV >> 4) | (byteV << 4)) & 255;
            int next = i + 1 < 20 ? transformed[i + 1] & 255 : transformed[0] & 255;
            transformed[i] = (byte) (~(reverseBits(next ^ rotated) ^ 20) & 255);
        }
        byte[] packet = new byte[26];
        packet[0] = (byte) 0x84; packet[1] = 0x04;
        packet[2] = (byte) (rand & 255);
        packet[3] = (byte) ((rand >>> 8) & 255);
        packet[4] = 0x40; packet[5] = 1;
        System.arraycopy(transformed, 0, packet, 6, 20);
        return Crypto.hex(packet);
    }

    private static String helios(long epoch, long random) {
        byte[] seed = new byte[8];
        System.arraycopy(le32(random), 0, seed, 0, 4);
        seed[4] = '8'; seed[5] = '6'; seed[6] = '6'; seed[7] = '2';
        String hex = Crypto.hex(Crypto.md5(seed));
        byte[] raw = hex.getBytes(StandardCharsets.US_ASCII);
        long[] o = {read64le(raw, 0), read64le(raw, 8), read64le(raw, 16), read64le(raw, 24)};
        long[] a = new long[35];
        long c = o[0], s = o[1], q0 = o[2], q1 = o[3];
        a[0] = o[0];
        for (int d = 0; d < 34; d++) {
            long x = (ror64(s, 8) + c) ^ d;
            long next = x ^ ror64(c, 61);
            a[d + 1] = next;
            s = q0; q0 = q1; q1 = x; c = next;
        }
        String message = epoch + "-" + CONFIG + "-8662";
        int pad = 16 - (message.length() % 16);
        byte[] padded = new byte[message.length() + pad];
        System.arraycopy(message.getBytes(StandardCharsets.US_ASCII), 0, padded, 0, message.length());
        for (int i = message.length(); i < padded.length; i++) padded[i] = (byte) pad;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(le32(random), 0, 4);
        for (int off = 0; off < padded.length; off += 16) {
            long x = read64le(padded, off), y = read64le(padded, off + 8);
            for (int k = 0; k < 34; k++) {
                y = a[k] ^ (x + ror64(y, 8));
                x = y ^ ror64(x, 61);
            }
            byte[] b = new byte[16];
            for (int i = 0; i < 8; i++) { b[i] = (byte) (x >>> (i * 8)); b[8 + i] = (byte) (y >>> (i * 8)); }
            out.write(b, 0, 16);
        }
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static String encode(String value) {
        StringBuilder out = new StringBuilder();
        for (byte bb : value.getBytes(StandardCharsets.UTF_8)) {
            int c = bb & 255;
            if ((c >= 0x41 && c <= 0x5a) || (c >= 0x61 && c <= 0x7a) || (c >= 0x30 && c <= 0x39)
                    || c == 0x2d || c == 0x5f || c == 0x2e || c == 0x7e) out.append((char) c);
            else out.append('%').append(String.format("%02X", c));
        }
        return out.toString();
    }
}
