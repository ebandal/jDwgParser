package io.dwg.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.junit.jupiter.api.Test;

/** Whether a picture fits in memory, asked in a JVM of its own with a small heap and a known collector. */
class MemoryCheckTest {
    private static final int MB = 1 << 20;

    @Test
    void whatIsNoLongerUsedCountsAsFree() throws Exception {
        Path java = Paths.get(System.getProperty("java.home"), "bin", "java");
        String classes = Paths.get(Convert.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                + File.pathSeparator
                + Paths.get(MemoryCheckTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Process p = new ProcessBuilder(java.toString(), "-XX:+UseSerialGC", "-Xms64m", "-Xmx64m", "-Xmn48m", "-cp", classes,
                Small.class.getName()).redirectErrorStream(true).start();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = p.getInputStream()) {
            for (int b = in.read(); b >= 0; b = in.read()) {
                out.write(b);
            }
        }
        assertEquals(0, p.waitFor(), out.toString());
        assertTrue(out.toString().contains("before false, room true, too much false"), out.toString());
    }

    /** Leaves 30 MB behind it, then asks for 40 of the 64 MB, and for 100. */
    static final class Small {
        static byte[] last;

        public static void main(String[] args) {
            for (int i = 0; i < 30; i++) {
                last = new byte[MB];
            }
            Runtime rt = Runtime.getRuntime();
            boolean before = 40L * MB <= (rt.maxMemory() - rt.totalMemory() + rt.freeMemory()) * 9 / 10;
            System.out.println("before " + before + ", room " + Convert.hasRoomFor(40L * MB)
                    + ", too much " + Convert.hasRoomFor(100L * MB));
        }
    }
}
