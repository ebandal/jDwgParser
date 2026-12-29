package io.dwg.acis;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads the records of an ACIS model from SAT text or SAB bytes.
 *
 * <p>Source: "SAT Save File Format", ACIS 7.0 manual chapter 2 (Spatial, 2001): header,
 * record structure, pointers (SAT {@code $n}, SAB tag 12), subtypes (tags 15 and 16),
 * terminator ({@code #}, tag 17) and the entity ID field that version 7.0 adds to every record.
 *
 * <p>Settled on the sample files (162 DWG files, 169 SAB and 12 SAT models, 2026-12-10), as the
 * manual gives no table of the other SAB tags and AutoCAD writes a changed format from ACIS
 * version 20800 on:
 * <ul>
 * <li>SAB starts with "ACIS BinaryFile" or "ASM BinaryFile4" (15 bytes), then four 4-byte
 *     little-endian integers as on the first SAT header line (version first).</li>
 * <li>Tags: 0x04 integer (4 bytes), 0x06 double (8 bytes), 0x07 string (1-byte length),
 *     0x0a and 0x0b the two values of a logical, 0x0d identifier and 0x0e identifier part that
 *     the next identifier follows after a dash (both with a 1-byte length), 0x13 position and
 *     0x14 vector (three doubles), 0x15 enumeration value (4 bytes). Each was fixed by reading
 *     the same model in SAT text and SAB (the "example" samples, saved as R2000 and R2004) and
 *     by every sample SAB reading to its end with them. The header strings and doubles before
 *     the first record use the same tags.</li>
 * <li>From version 20800 every record starts with the attribute pointer, the entity ID and
 *     one more pointer before the class data (SAT 7.0 has the first two); SAT before 7.0 has
 *     the attribute pointer only. A transform has no such third pointer: its rows follow the
 *     entity ID (191 models of the samples; with the first row read, the point the DWG entity
 *     stores for its model lies within the edges of every one of them).</li>
 * <li>SAT before version 2.0 (AutoCAD writes 106) has a one-line header, later ones three
 *     lines (400 in the samples).</li>
 * </ul>
 */
public final class AcisReader {

    private AcisReader() {}

    /** A model whose bytes or text this reader does not understand. */
    public static final class FormatException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        FormatException(String message) {
            super(message);
        }
    }

    /** The records of a model in file order, so that a pointer is an index into the list. */
    public static final class Model {
        public final int version;
        public final List<AcisRecord> records;

        Model(int version, List<AcisRecord> records) {
            this.version = version;
            this.records = records;
        }
    }

    static int prefixFields(int version) {
        if (version >= 20800) {
            return 3;
        }
        return version >= 700 ? 2 : 1;
    }

    // ---------------------------------------------------------------- SAB

    public static Model sab(byte[] bytes) {
        String magic = bytes.length < 31 ? "" : new String(bytes, 0, 15, StandardCharsets.ISO_8859_1);
        if (!magic.equals("ACIS BinaryFile") && !magic.equals("ASM BinaryFile4")) {
            throw new FormatException("not a SAB model");
        }
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        b.position(15);
        int version = b.getInt();
        b.getInt();
        b.getInt();
        b.getInt();
        int prefix = prefixFields(version);
        List<AcisRecord> records = new ArrayList<>();
        List<AcisToken> fields = new ArrayList<>();
        String name = null;
        StringBuilder part = new StringBuilder();
        while (b.hasRemaining()) {
            int tag = b.get() & 0xff;
            switch (tag) {
            case 0x04:
                fields.add(AcisToken.integer(b.getInt()));
                break;
            case 0x06:
                fields.add(AcisToken.real(b.getDouble()));
                break;
            case 0x07:
                fields.add(AcisToken.string(text(b)));
                break;
            case 0x0a:
            case 0x0b:
                fields.add(AcisToken.logical(tag == 0x0a));
                break;
            case 0x0c:
                fields.add(AcisToken.pointer(b.getInt()));
                break;
            case 0x0d: {
                String w = part.append(text(b)).toString();
                part.setLength(0);
                if (name == null) {
                    if (w.startsWith("End-of-")) {
                        return new Model(version, records);
                    }
                    name = w;
                    fields.clear();         // the header fields before the first record
                } else {
                    fields.add(AcisToken.word(w));
                }
                break;
            }
            case 0x0e:
                part.append(text(b)).append('-');
                break;
            case 0x0f:
                fields.add(AcisToken.OPEN);
                break;
            case 0x10:
                fields.add(AcisToken.CLOSE);
                break;
            case 0x11:
                if (name == null) {
                    throw new FormatException("record without a name at " + (b.position() - 1));
                }
                records.add(record(name, fields, prefix));
                name = null;
                fields = new ArrayList<>();
                break;
            case 0x13:
            case 0x14:
                fields.add(AcisToken.triple(b.getDouble(), b.getDouble(), b.getDouble()));
                break;
            case 0x15:
                fields.add(AcisToken.enumeration(b.getInt()));
                break;
            default:
                throw new FormatException(String.format("unknown SAB tag 0x%02x at %d", tag, b.position() - 1));
            }
        }
        return new Model(version, records);
    }

    private static String text(ByteBuffer b) {
        int n = b.get() & 0xff;
        byte[] s = new byte[n];
        b.get(s);
        return new String(s, StandardCharsets.ISO_8859_1);
    }

    private static AcisRecord record(String name, List<AcisToken> fields, int prefix) {
        int skip = Math.min(prefix, fields.size());
        if (skip == 3 && name.equals("transform") && fields.get(2).kind != AcisToken.Kind.POINTER) {
            skip = 2;
        }
        return new AcisRecord(name, new ArrayList<>(fields.subList(skip, fields.size())));
    }

    // ---------------------------------------------------------------- SAT

    public static Model sat(String text) {
        String[] lines = text.split("\r?\n", -1);
        String[] head = lines[0].trim().split("\\s+");
        int version;
        try {
            version = Integer.parseInt(head[0]);
        } catch (NumberFormatException e) {
            throw new FormatException("not a SAT model");
        }
        int first = version < 200 ? 1 : 3;
        StringBuilder body = new StringBuilder();
        for (int i = first; i < lines.length; i++) {
            body.append(lines[i]).append('\n');
        }
        int prefix = prefixFields(version);
        List<AcisRecord> records = new ArrayList<>();
        List<AcisToken> fields = new ArrayList<>();
        String name = null;
        String s = body.toString();
        int p = 0;
        while (true) {
            while (p < s.length() && Character.isWhitespace(s.charAt(p))) {
                p++;
            }
            if (p >= s.length()) {
                break;
            }
            int q = p;
            while (q < s.length() && !Character.isWhitespace(s.charAt(q))) {
                q++;
            }
            String t = s.substring(p, q);
            p = q;
            if (t.equals("#")) {
                if (name == null) {
                    throw new FormatException("record without a name");
                }
                records.add(record(name, fields, prefix));
                name = null;
                fields = new ArrayList<>();
            } else if (name == null) {
                if (t.startsWith("End-of-")) {
                    break;
                }
                if (!isNumber(t)) {             // else an optional sequence number "-12"
                    name = t;
                }
            } else if (t.startsWith("$")) {
                fields.add(AcisToken.pointer(Integer.parseInt(t.substring(1))));
            } else if (t.equals("{")) {
                fields.add(AcisToken.OPEN);
            } else if (t.equals("}")) {
                fields.add(AcisToken.CLOSE);
            } else if (t.startsWith("@") && t.length() > 1 && isNumber(t.substring(1))) {
                int n = Integer.parseInt(t.substring(1));
                int start = Math.min(p + 1, s.length());
                fields.add(AcisToken.string(s.substring(start, Math.min(start + n, s.length()))));
                p = start + n;
            } else if (isNumber(t)) {
                if (t.matches("-?\\d+")) {
                    fields.add(AcisToken.integer(Long.parseLong(t)));
                } else {
                    fields.add(AcisToken.real(Double.parseDouble(t)));
                }
            } else {
                fields.add(AcisToken.word(t));
            }
        }
        return new Model(version, records);
    }

    private static boolean isNumber(String t) {
        return t.matches("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?");
    }
}
