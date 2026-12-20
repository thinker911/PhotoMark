package com.thinker.photomark;

import java.security.MessageDigestSpi;

/** MD4（NTLM 口令哈希要用，系统不提供），RFC 1320 实现 */
public final class Md4 extends MessageDigestSpi {

    private final int[] x = new int[16];
    private final byte[] buf = new byte[64];
    private int bufLen;
    private long total;
    private int a, b, c, d;

    public Md4() {
        reset0();
    }

    private void reset0() {
        a = 0x67452301;
        b = 0xefcdab89;
        c = 0x98badcfe;
        d = 0x10325476;
        bufLen = 0;
        total = 0;
    }

    private static int rotl(int v, int s) {
        return (v << s) | (v >>> (32 - s));
    }

    private static int F(int x, int y, int z) { return (x & y) | (~x & z); }

    private static int G(int x, int y, int z) { return (x & y) | (x & z) | (y & z); }

    private static int H(int x, int y, int z) { return x ^ y ^ z; }

    private void process() {
        for (int i = 0; i < 16; i++) {
            x[i] = (buf[i * 4] & 0xff)
                    | ((buf[i * 4 + 1] & 0xff) << 8)
                    | ((buf[i * 4 + 2] & 0xff) << 16)
                    | ((buf[i * 4 + 3] & 0xff) << 24);
        }
        int aa = a, bb = b, cc = c, dd = d;
        a = rotl(a + F(b, c, d) + x[0], 3);
        d = rotl(d + F(a, b, c) + x[1], 7);
        c = rotl(c + F(d, a, b) + x[2], 11);
        b = rotl(b + F(c, d, a) + x[3], 19);
        a = rotl(a + F(b, c, d) + x[4], 3);
        d = rotl(d + F(a, b, c) + x[5], 7);
        c = rotl(c + F(d, a, b) + x[6], 11);
        b = rotl(b + F(c, d, a) + x[7], 19);
        a = rotl(a + F(b, c, d) + x[8], 3);
        d = rotl(d + F(a, b, c) + x[9], 7);
        c = rotl(c + F(d, a, b) + x[10], 11);
        b = rotl(b + F(c, d, a) + x[11], 19);
        a = rotl(a + F(b, c, d) + x[12], 3);
        d = rotl(d + F(a, b, c) + x[13], 7);
        c = rotl(c + F(d, a, b) + x[14], 11);
        b = rotl(b + F(c, d, a) + x[15], 19);

        a = rotl(a + G(b, c, d) + 0x5a827999 + x[0], 3);
        d = rotl(d + G(a, b, c) + 0x5a827999 + x[4], 5);
        c = rotl(c + G(d, a, b) + 0x5a827999 + x[8], 9);
        b = rotl(b + G(c, d, a) + 0x5a827999 + x[12], 13);
        a = rotl(a + G(b, c, d) + 0x5a827999 + x[1], 3);
        d = rotl(d + G(a, b, c) + 0x5a827999 + x[5], 5);
        c = rotl(c + G(d, a, b) + 0x5a827999 + x[9], 9);
        b = rotl(b + G(c, d, a) + 0x5a827999 + x[13], 13);
        a = rotl(a + G(b, c, d) + 0x5a827999 + x[2], 3);
        d = rotl(d + G(a, b, c) + 0x5a827999 + x[6], 5);
        c = rotl(c + G(d, a, b) + 0x5a827999 + x[10], 9);
        b = rotl(b + G(c, d, a) + 0x5a827999 + x[14], 13);
        a = rotl(a + G(b, c, d) + 0x5a827999 + x[3], 3);
        d = rotl(d + G(a, b, c) + 0x5a827999 + x[7], 5);
        c = rotl(c + G(d, a, b) + 0x5a827999 + x[11], 9);
        b = rotl(b + G(c, d, a) + 0x5a827999 + x[15], 13);

        a = rotl(a + H(b, c, d) + 0x6ed9eba1 + x[0], 3);
        d = rotl(d + H(a, b, c) + 0x6ed9eba1 + x[8], 9);
        c = rotl(c + H(d, a, b) + 0x6ed9eba1 + x[4], 11);
        b = rotl(b + H(c, d, a) + 0x6ed9eba1 + x[12], 15);
        a = rotl(a + H(b, c, d) + 0x6ed9eba1 + x[2], 3);
        d = rotl(d + H(a, b, c) + 0x6ed9eba1 + x[10], 9);
        c = rotl(c + H(d, a, b) + 0x6ed9eba1 + x[6], 11);
        b = rotl(b + H(c, d, a) + 0x6ed9eba1 + x[14], 15);
        a = rotl(a + H(b, c, d) + 0x6ed9eba1 + x[1], 3);
        d = rotl(d + H(a, b, c) + 0x6ed9eba1 + x[9], 9);
        c = rotl(c + H(d, a, b) + 0x6ed9eba1 + x[5], 11);
        b = rotl(b + H(c, d, a) + 0x6ed9eba1 + x[13], 15);
        a = rotl(a + H(b, c, d) + 0x6ed9eba1 + x[3], 3);
        d = rotl(d + H(a, b, c) + 0x6ed9eba1 + x[11], 9);
        c = rotl(c + H(d, a, b) + 0x6ed9eba1 + x[7], 11);
        b = rotl(b + H(c, d, a) + 0x6ed9eba1 + x[15], 15);
        a += aa;
        b += bb;
        c += cc;
        d += dd;
    }

    @Override
    protected void engineReset() {
        reset0();
    }

    @Override
    protected void engineUpdate(byte in) {
        buf[bufLen++] = in;
        total++;
        if (bufLen == 64) {
            process();
            bufLen = 0;
        }
    }

    @Override
    protected void engineUpdate(byte[] in, int off, int len) {
        total += len;
        if (bufLen > 0) {
            int need = 64 - bufLen;
            if (len < need) {
                System.arraycopy(in, off, buf, bufLen, len);
                bufLen += len;
                return;
            }
            System.arraycopy(in, off, buf, bufLen, need);
            process();
            off += need;
            len -= need;
            bufLen = 0;
        }
        while (len >= 64) {
            System.arraycopy(in, off, buf, 0, 64);
            process();
            off += 64;
            len -= 64;
        }
        if (len > 0) {
            System.arraycopy(in, off, buf, 0, len);
            bufLen = len;
        }
    }

    @Override
    protected byte[] engineDigest() {
        long bits = total * 8;
        byte[] pad = new byte[64];
        pad[0] = (byte) 0x80;
        int padLen = bufLen < 56 ? 56 - bufLen : 120 - bufLen;
        engineUpdate(pad, 0, padLen);
        byte[] len = new byte[8];
        for (int i = 0; i < 8; i++) len[i] = (byte) (bits >>> (8 * i));
        engineUpdate(len, 0, 8);
        byte[] out = new byte[16];
        put(out, 0, a);
        put(out, 4, b);
        put(out, 8, c);
        put(out, 12, d);
        reset0();
        return out;
    }

    private static void put(byte[] o, int off, int v) {
        o[off] = (byte) v;
        o[off + 1] = (byte) (v >>> 8);
        o[off + 2] = (byte) (v >>> 16);
        o[off + 3] = (byte) (v >>> 24);
    }
}
