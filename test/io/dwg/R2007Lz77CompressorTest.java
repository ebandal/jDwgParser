package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import io.dwg.core.util.Lz77Decompressor;
import io.dwg.core.util.R2007Lz77Compressor;
import io.dwg.tools.ObjectRoundTrip;

/** What {@link R2007Lz77Compressor} writes decompresses to what it was given, and is shorter. */
class R2007Lz77CompressorTest {

    private static void roundTrip(byte[] data) throws Exception {
        byte[] c = R2007Lz77Compressor.compress(data);
        if (c == null) {
            return;                                       // not shorter: stored as it is
        }
        assertTrue(c.length < data.length);
        assertArrayEquals(data, new Lz77Decompressor().decompress(c, data.length));
    }

    @Test
    void randomAndRepetitiveData() throws Exception {
        Random r = new Random(7);
        for (int n : new int[] {11, 12, 19, 20, 22, 23, 24, 40, 300, 0x110, 0x7400, 0xF800, 0x20000}) {
            byte[] random = new byte[n];
            r.nextBytes(random);
            roundTrip(random);
            byte[] zeros = new byte[n];
            roundTrip(zeros);                              // matches at distance 1
            byte[] text = new byte[n];
            for (int i = 0; i < n; i++) {
                text[i] = (byte) "abcabcabd the quick brown fox ".charAt((i * 7 + i / 13) % 30);
            }
            roundTrip(text);
            byte[] sparse = new byte[n];                   // matches of every length at every distance
            for (int i = 0; i < n; i++) {
                sparse[i] = (byte) (r.nextInt(8) == 0 ? r.nextInt(4) : 0);
            }
            roundTrip(sparse);
            byte[] runs = new byte[n];                     // literal runs of every length between matches
            for (int i = 0; i < n; ) {
                int literal = r.nextInt(40);
                for (int k = 0; k < literal && i < n; k++) {
                    runs[i++] = (byte) r.nextInt();
                }
                int match = 3 + r.nextInt(60);
                for (int k = 0; k < match && i < n; k++, i++) {
                    runs[i] = i >= 16 ? runs[i - 1 - r.nextInt(Math.min(i, 16))] : 0;
                }
            }
            roundTrip(runs);
        }
        byte[] block = new byte[0x9000];                   // far matches: a random block repeated
        r.nextBytes(block);
        byte[] far = new byte[0x20000];
        for (int i = 0; i < far.length; i++) {
            far[i] = block[i % block.length];
        }
        roundTrip(far);
        assertNull(R2007Lz77Compressor.compress(new byte[10]), "too short to compress");
    }

    /** One match at each limit of the opcodes' distances and lengths, before and after other matches. */
    @Test
    void limitsOfTheOpcodes() throws Exception {
        Random r = new Random(11);
        int[] distances = {1, 2, 15, 16, 0x1FF, 0x200, 0x201, 0xFFF, 0x1000, 0x1001, 0x1FFF, 0x2000, 0x2001, 0xFFFE, 0xFFFF};
        int[] lengths = {3, 4, 14, 15, 18, 19, 34, 35, 50, 51, 255, 256, 600};
        for (int d : distances) {
            for (int length : lengths) {
                for (int before = 0; before < 3; before++) {
                    byte[] data = new byte[20 + d + length + 20];
                    r.nextBytes(data);
                    System.arraycopy(data, 10, data, 10 + d, length);
                    if (before == 1) {
                        System.arraycopy(data, 10 + d - 9, data, 10 + d - 6, 6);   // a match right before it
                    } else if (before == 2 && 10 + d + length + 8 < data.length) {
                        System.arraycopy(data, 10 + d, data, 10 + d + length, 8);   // a match right after it
                    }
                    roundTrip(data);
                }
            }
        }
    }

    /** Every section of the R2007 samples, compressed and decompressed again. */
    @Test
    void sectionsOfTheSamples() throws Exception {
        Samples.assumePresent();
        List<File> files = new ArrayList<>();
        ObjectRoundTrip.collect(Samples.DIR, files);
        int checked = 0;
        for (File f : files) {
            byte[] b = Files.readAllBytes(f.toPath());
            if (b.length < 6 || !new String(b, 0, 6, "US-ASCII").equals("AC1021")) {
                continue;
            }
            io.dwg.format.r2007.R2007FileLayout l = io.dwg.format.r2007.R2007FileLayout.read(b);
            for (String s : l.sectionNames()) {
                byte[] data = l.sectionData(s);
                if (data != null && data.length > 0) {
                    roundTrip(data);
                    checked++;
                }
            }
        }
        assertTrue(checked > 0, "no R2007 samples");
    }
}
