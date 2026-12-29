package io.dwg.render;

import java.awt.Font;
import java.awt.FontFormatException;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The TrueType and OpenType fonts of some folders, found by family name or by file name. The files
 * are opened when a family is asked for the first time. Tables read: OpenType specification,
 * "Font File" (offset table, TTC header), "name", "head" and "OS/2".
 */
final class TrueTypeFonts {

    private static final int MAX_FONTS_OF_A_FILE = 64;
    private static final int MAX_TABLE = 1 << 20;
    private static final int DEPTH = 6;
    private static TrueTypeFonts installed;

    /** One font of a file. */
    static final class Face {
        final Path file;
        final long offset;                      // of its offset table
        final boolean collection;
        final boolean bold;
        final boolean italic;
        final double averageWidth;              // xAvgCharWidth in ems
        final List<String> families = new ArrayList<>();
        final List<String> fullNames = new ArrayList<>();
        boolean inUse;                          // an installed font: the file may be kept open
        private boolean tried;
        private Font font;

        private Face(Path file, long offset, boolean collection, boolean bold, boolean italic, double averageWidth) {
            this.file = file;
            this.offset = offset;
            this.collection = collection;
            this.bold = bold;
            this.italic = italic;
            this.averageWidth = averageWidth;
        }

        /** The font, or null if it cannot be used. */
        synchronized Font font() {
            if (!tried) {
                tried = true;
                try {
                    // createFont takes the first font of a collection only: give it the one meant
                    if (collection) {
                        font = Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(alone(this)));
                    } else if (inUse) {
                        font = Font.createFont(Font.TRUETYPE_FONT, file.toFile());
                    } else {
                        // from the file itself, Java keeps it open: it could not be deleted on Windows
                        try (InputStream in = new BufferedInputStream(Files.newInputStream(file))) {
                            font = Font.createFont(Font.TRUETYPE_FONT, in);
                        }
                    }
                } catch (IOException | FontFormatException | RuntimeException e) {
                    font = null;                // as a font that is not there
                }
            }
            return font;
        }
    }

    private final Map<String, Path> files = new TreeMap<>();        // lower case name -> the first file of it
    private Map<String, List<Face>> families;
    private boolean inUse;
    private final Map<Path, List<Face>> faces = new HashMap<>();

    /** @param depth how many levels of folders to look in */
    TrueTypeFonts(List<Path> folders, int depth) {
        for (Path folder : folders) {
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (Stream<Path> s = Files.walk(folder, depth)) {
                s.forEach(p -> {
                    String name = p.getFileName() == null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.matches(".*\\.(ttf|ttc|otf)")) {
                        files.putIfAbsent(name, p);
                    }
                });
            } catch (IOException | java.io.UncheckedIOException | SecurityException e) {
                // what cannot be read has no fonts
            }
        }
    }

    /** The fonts installed on this computer, read once. */
    static synchronized TrueTypeFonts installed() {
        if (installed == null) {
            List<Path> folders = new ArrayList<>();
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT), home = System.getProperty("user.home", "");
            if (os.contains("win")) {
                String windows = System.getenv("WINDIR"), local = System.getenv("LOCALAPPDATA");
                folder(folders, windows == null ? "C:\\Windows" : windows, "Fonts");
                if (local != null) {
                    folder(folders, local, "Microsoft", "Windows", "Fonts");
                }
            } else if (os.contains("mac")) {
                folder(folders, home, "Library", "Fonts");
                folder(folders, "/Library/Fonts");
                folder(folders, "/System/Library/Fonts");
            } else {
                folder(folders, home, ".local", "share", "fonts");
                folder(folders, home, ".fonts");
                folder(folders, "/usr/local/share/fonts");
                folder(folders, "/usr/share/fonts");
            }
            installed = new TrueTypeFonts(folders, DEPTH);
            installed.inUse = true;
        }
        return installed;
    }

    private static void folder(List<Path> out, String first, String... more) {
        try {
            out.add(Paths.get(first, more));
        } catch (java.nio.file.InvalidPathException e) {
            // no such folder
        }
    }

    /** The font of a family nearest to a style, or null without the family. */
    synchronized Face byFamily(String family, boolean bold, boolean italic) {
        if (family == null || family.trim().isEmpty() || files.isEmpty()) {
            return null;
        }
        if (families == null) {
            families = new HashMap<>();
            for (Path file : files.values()) {
                for (Face f : facesOf(file)) {
                    for (String name : f.families) {
                        families.computeIfAbsent(key(name), k -> new ArrayList<>()).add(f);
                    }
                }
            }
            Map<String, List<Face>> full = new LinkedHashMap<>();       // a full name is no family of another font
            for (List<Face> of : faces.values()) {
                for (Face f : of) {
                    for (String name : f.fullNames) {
                        full.computeIfAbsent(key(name), k -> new ArrayList<>()).add(f);
                    }
                }
            }
            full.forEach(families::putIfAbsent);
        }
        Face best = null;
        int bestScore = -1;
        for (Face f : families.getOrDefault(key(family), Collections.emptyList())) {
            int score = (f.bold == bold ? 2 : 0) + (f.italic == italic ? 1 : 0);
            if (score > bestScore) {
                best = f;
                bestScore = score;
            }
        }
        return best;
    }

    /** The first font of a file, by its name without folder and case; null if there is none. */
    synchronized Face byFile(String file) {
        if (file == null) {
            return null;
        }
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1).trim().toLowerCase(Locale.ROOT);
        Path p = files.get(name);
        if (p == null && !name.isEmpty() && name.indexOf('.') < 0) {
            p = files.get(name + ".ttf");
        }
        List<Face> of = p == null ? Collections.emptyList() : facesOf(p);
        return of.isEmpty() ? null : of.get(0);
    }

    private static String key(String name) {
        String s = name.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("@") ? s.substring(1) : s;                  // '@': the family for vertical text
    }

    private List<Face> facesOf(Path file) {
        return faces.computeIfAbsent(file, p -> {
            try {
                List<Face> read = read(p);
                read.forEach(f -> f.inUse = inUse);
                return read;
            } catch (IOException | RuntimeException e) {
                return Collections.emptyList();                         // a damaged file
            }
        });
    }

    // --- the files ---

    static List<Face> read(Path file) throws IOException {
        List<Face> out = new ArrayList<>();
        try (RandomAccessFile in = new RandomAccessFile(file.toFile(), "r")) {
            in.seek(0);
            if (in.readInt() != 0x74746366) {                           // 'ttcf'
                out.add(face(in, file, 0L, false));
                return out;
            }
            in.readInt();                                               // version
            int n = Math.min(in.readInt(), MAX_FONTS_OF_A_FILE);
            for (int i = 0; i < n; i++) {
                in.seek(12L + 4L * i);
                out.add(face(in, file, in.readInt() & 0xFFFFFFFFL, true));
            }
        }
        return out;
    }

    private static Face face(RandomAccessFile in, Path file, long offset, boolean collection) throws IOException {
        Map<String, long[]> tables = tables(in, offset);
        ByteBuffer head = table(in, tables.get("head"), 54), os2 = table(in, tables.get("OS/2"), 78), names = table(in, tables.get("name"), MAX_TABLE);
        int style = head.remaining() < 46 ? 0 : head.getShort(44);      // macStyle
        int unitsPerEm = head.remaining() < 20 ? 0 : head.getShort(18) & 0xFFFF;
        boolean bold = (style & 1) != 0, italic = (style & 2) != 0;
        double average = 0.0;
        if (os2.remaining() >= 64) {
            average = unitsPerEm == 0 ? 0.0 : (double) os2.getShort(2) / unitsPerEm;
            bold |= (os2.getShort(62) & 0x20) != 0;                     // fsSelection
            italic |= (os2.getShort(62) & 1) != 0;
        }
        Face f = new Face(file, offset, collection, bold, italic, average);
        int count = names.remaining() < 6 ? 0 : names.getShort(2) & 0xFFFF, storage = count == 0 ? 0 : names.getShort(4) & 0xFFFF;
        for (int i = 0; i < count && 18 + 12 * i <= names.limit(); i++) {
            int at = 6 + 12 * i, platform = names.getShort(at), id = names.getShort(at + 6) & 0xFFFF;
            int length = names.getShort(at + 8) & 0xFFFF, from = storage + (names.getShort(at + 10) & 0xFFFF);
            if (id != 1 && id != 4 || from + length > names.limit()) {
                continue;
            }
            byte[] b = new byte[length];
            names.position(from);
            names.get(b);
            String name = new String(b, platform == 1 ? StandardCharsets.ISO_8859_1 : StandardCharsets.UTF_16BE);
            List<String> to = id == 1 ? f.families : f.fullNames;
            if (!name.trim().isEmpty() && !to.contains(name)) {
                to.add(name);
            }
        }
        return f;
    }

    /** The tables of a font: tag to {offset, length}. */
    private static Map<String, long[]> tables(RandomAccessFile in, long offset) throws IOException {
        in.seek(offset + 4);
        int n = in.readUnsignedShort();
        byte[] b = new byte[16 * n];
        in.seek(offset + 12);
        in.readFully(b);
        ByteBuffer d = ByteBuffer.wrap(b);
        Map<String, long[]> tables = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            tables.put(new String(b, 16 * i, 4, StandardCharsets.ISO_8859_1),
                    new long[] { d.getInt(16 * i + 8) & 0xFFFFFFFFL, d.getInt(16 * i + 12) & 0xFFFFFFFFL });
        }
        return tables;
    }

    private static ByteBuffer table(RandomAccessFile in, long[] place, int most) throws IOException {
        if (place == null || place[0] >= in.length()) {
            return ByteBuffer.allocate(0);
        }
        byte[] b = new byte[(int) Math.min(Math.min(place[1], most), in.length() - place[0])];
        in.seek(place[0]);
        in.readFully(b);
        return ByteBuffer.wrap(b);
    }

    /** One font of a collection as a file of its own. */
    private static byte[] alone(Face f) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(f.file.toFile(), "r")) {
            Map<String, long[]> tables = tables(in, f.offset);
            long size = 12L + 16L * tables.size();
            for (long[] t : tables.values()) {
                if (t[0] + t[1] > in.length()) {
                    throw new IOException("a table ends after the file");
                }
                size += t[1] + 3 & ~3L;
            }
            if (size > Math.min(Integer.MAX_VALUE - 16, in.length() + 12L + 16L * tables.size() + 4L * tables.size())) {
                throw new IOException("tables larger than the file");
            }
            byte[] out = new byte[(int) size];
            in.seek(f.offset);
            in.readFully(out, 0, 12 + 16 * tables.size());
            ByteBuffer d = ByteBuffer.wrap(out);
            int at = 12 + 16 * tables.size();
            int i = 0;
            for (long[] t : tables.values()) {
                d.putInt(12 + 16 * i++ + 8, at);
                in.seek(t[0]);
                in.readFully(out, at, (int) t[1]);
                at += (int) (t[1] + 3 & ~3L);
            }
            return out;
        }
    }
}
