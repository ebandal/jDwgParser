package io.dwg.core.util;

/**
 * Reed-Solomon encoding of R2007 files (spec §5.13): code words of 255 bytes, k data bytes and
 * 255 - k parity bytes, over GF(256) made with the given primitive polynomial. Written from Lin
 * and Costello, "Error Control Coding" (2nd ed.), chapter 7: a systematic code whose generator
 * has the roots α^first .. α^(first + 254 - k); the parity is the remainder of the data times
 * x^(255-k) divided by the generator.
 *
 * <p>The specification gives the two configurations: data pages (255, 251) with the polynomial
 * x^8+x^4+x^3+x^2+1 and system pages (255, 239) with x^8+x^6+x^5+x^3+1. Found on the 19 R2007
 * samples, where the specification is silent: the first root is α^1, and byte j of a code word
 * is the coefficient of x^j (the data is the high part, its last byte the highest coefficient;
 * the parity follows, lowest coefficient first). So all code words of the file headers, page
 * maps, section maps and interleaved data pages come out as in the files. The parity of
 * non-interleaved data pages (encoding 1) is not that of the bytes in the file: not known.
 */
public final class ReedSolomon {

    /** Data pages: (255, 251), polynomial 0x11D. */
    public static final ReedSolomon DATA = new ReedSolomon(0x11D, 251, 1);
    /** System pages and the file header: (255, 239), polynomial 0x169. */
    public static final ReedSolomon SYSTEM = new ReedSolomon(0x169, 239, 1);

    public static final int N = 255;

    private final int[] exp = new int[512];
    private final int[] log = new int[256];
    private final int[] generator;            // coefficients, highest degree first, generator[0] = 1
    public final int k;

    /**
     * @param polynomial the primitive polynomial, x^8 included
     * @param k          the data bytes per code word
     * @param first      the exponent of the generator's first root
     */
    public ReedSolomon(int polynomial, int k, int first) {
        this.k = k;
        int x = 1;
        for (int i = 0; i < 255; i++) {
            exp[i] = x;
            log[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= polynomial;
            }
        }
        for (int i = 255; i < 512; i++) {
            exp[i] = exp[i - 255];
        }
        int parity = N - k;
        int[] g = {1};
        for (int i = 0; i < parity; i++) {
            // g(x) * (x + α^(first + i)): in GF(2^m) minus is plus
            int root = exp[(first + i) % 255];
            int[] next = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) {
                next[j] ^= g[j];
                next[j + 1] ^= multiply(g[j], root);
            }
            g = next;
        }
        generator = g;
    }

    private int multiply(int a, int b) {
        return a == 0 || b == 0 ? 0 : exp[log[a] + log[b]];
    }

    /** The 255 - k parity bytes of the k bytes of {@code data} from {@code at}, in their order in the file. */
    public byte[] parity(byte[] data, int at) {
        byte[] p = remainder(data, at);
        byte[] out = new byte[p.length];
        for (int j = 0; j < p.length; j++) {
            out[j] = p[p.length - 1 - j];
        }
        return out;
    }

    /** The remainder, highest coefficient first, of the data taken last byte first. */
    private byte[] remainder(byte[] data, int at) {
        int parity = N - k;
        int[] r = new int[parity];
        for (int i = k - 1; i >= 0; i--) {
            int feedback = (data[at + i] & 0xFF) ^ r[0];
            System.arraycopy(r, 1, r, 0, parity - 1);
            r[parity - 1] = 0;
            if (feedback != 0) {
                for (int j = 0; j < parity; j++) {
                    r[j] ^= multiply(generator[j + 1], feedback);
                }
            }
        }
        byte[] out = new byte[parity];
        for (int j = 0; j < parity; j++) {
            out[j] = (byte) r[j];
        }
        return out;
    }

    /**
     * {@code blocks} code words of the {@code blocks * k} bytes of {@code data}: interleaved
     * (byte j of code word i at j * blocks + i, §5.13.2) or not (the data blocks, then the parity
     * blocks, §5.13.1).
     */
    public byte[] encode(byte[] data, int blocks, boolean interleaved) {
        byte[] out = new byte[blocks * N];
        int parity = N - k;
        for (int b = 0; b < blocks; b++) {
            byte[] p = parity(data, b * k);
            if (interleaved) {
                for (int j = 0; j < k; j++) {
                    out[j * blocks + b] = data[b * k + j];
                }
                for (int j = 0; j < parity; j++) {
                    out[(k + j) * blocks + b] = p[j];
                }
            } else {
                System.arraycopy(data, b * k, out, b * k, k);
                System.arraycopy(p, 0, out, blocks * k + b * parity, parity);
            }
        }
        return out;
    }
}
