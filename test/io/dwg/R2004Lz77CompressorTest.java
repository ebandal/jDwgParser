package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import java.util.Random;

import org.junit.jupiter.api.Test;

import io.dwg.core.util.R2004Lz77Compressor;
import io.dwg.core.util.R2004Lz77Decompressor;

/** What {@link R2004Lz77Compressor} writes decompresses to what it was given. */
class R2004Lz77CompressorTest {

    private static void roundTrip(byte[] data) {
        byte[] c = R2004Lz77Compressor.compress(data);
        assertArrayEquals(data, new R2004Lz77Decompressor().decompress(c, data.length));
    }

    @Test
    void randomAndRepetitiveData() {
        Random r = new Random(7);
        for (int n : new int[] {4, 5, 7, 18, 19, 20, 300, 0x7400, 0x20000}) {
            byte[] random = new byte[n];
            r.nextBytes(random);
            roundTrip(random);
            roundTrip(new byte[n]);                       // zeros: long matches at distance 1
            byte[] text = new byte[n];
            for (int i = 0; i < n; i++) {
                text[i] = (byte) "abcabcabd the quick brown fox ".charAt((i * 7 + i / 13) % 30);
            }
            roundTrip(text);
            byte[] sparse = new byte[n];                  // matches at every distance and length
            for (int i = 0; i < n; i++) {
                sparse[i] = (byte) (r.nextInt(8) == 0 ? r.nextInt(4) : 0);
            }
            roundTrip(sparse);
        }
        // far matches (distance 0x4000-0xC000): a random block repeated
        byte[] block = new byte[0x5000];
        r.nextBytes(block);
        byte[] far = new byte[0x10000];
        for (int i = 0; i < far.length; i++) {
            far[i] = block[i % block.length];
        }
        roundTrip(far);
        byte[] far3 = new byte[0xC100];
        r.nextBytes(far3);
        for (int d : new int[] {0x4001, 0x8000, 0x8001, 0xBFFF}) {    // 3-byte matches far back
            System.arraycopy(far3, 10, far3, 10 + d, 3);
        }
        roundTrip(far3);
    }
}
