package io.dwg.sections.objects.readers;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.BitWriter;
import io.dwg.core.type.CmColor;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.ValueHolder;

/**
 * Reads fields listed as in the specification's tables, "NAME TYPE", into an object's named
 * values. Types: B, RC, BS, BL, RL, BD, RD, 2RD, 2BD, 3BD, CMC, TV, X2 and X4 (2 and 4 raw bits).
 *
 * <p>{@link Io} runs one description of an object's fields both ways: a reader that describes
 * its fields with it reads them with {@link #reading} and writes them with {@link #writing}, so
 * the two cannot drift apart.
 */
final class Fields {

    private Fields() {
    }

    static void read(ValueHolder record, BitStreamReader r, String... specs) {
        for (String spec : specs) {
            int space = spec.indexOf(' ');
            record.setValue(spec.substring(0, space), read(spec.substring(space + 1), r));
        }
    }

    /**
     * Writes the named values of {@code record} as {@code specs} list them. A missing value is
     * written as {@link io.dwg.sections.header.VersionDefaults#field} gives it, else as zero, false or "".
     */
    static void write(ValueHolder record, BitWriter w, DwgVersion v, String... specs) {
        for (String spec : specs) {
            int space = spec.indexOf(' ');
            String name = spec.substring(0, space);
            Object value = record.value(name);
            if (value == null && record instanceof io.dwg.entities.DwgObject) {
                value = io.dwg.sections.header.VersionDefaults.field(
                        ((io.dwg.entities.DwgObject) record).objectType().name(), name);
            }
            write(spec.substring(space + 1), value, w, v);
        }
    }

    static void write(String type, Object value, BitWriter w, DwgVersion v) {
        switch (type) {
            case "B":   w.writeBit(Boolean.TRUE.equals(value)); break;
            case "RC":  w.writeRawChar((int) number(value)); break;
            case "BS":  w.writeBitShort((int) number(value)); break;
            case "BL":  w.writeBitLong((int) number(value)); break;
            case "BD":  w.writeBitDouble(real(value)); break;
            case "RD":  w.writeRawDouble(real(value)); break;
            case "RL":  w.writeRawLong(number(value) & 0xFFFFFFFFL); break;
            case "2BD": { Point3D p = point(value); w.write2BitDouble(p.x(), p.y()); break; }
            case "2RD": { Point3D p = point(value); w.write2RawDouble(p.x(), p.y()); break; }
            case "3BD": w.write3BitDouble(point(value)); break;
            case "CMC": Colors.write((CmColor) value, w, v); break;
            case "TV":  w.writeVariableText(value == null ? "" : value.toString()); break;
            case "X2":  w.writeBits((int) number(value), 2); break;
            case "X4":  w.writeBits((int) number(value), 4); break;
            default:    throw new IllegalArgumentException("unknown field type " + type);
        }
    }

    private static long number(Object value) {
        if (value instanceof Boolean) {
            return (Boolean) value ? 1 : 0;
        }
        return value == null ? 0 : ((Number) value).longValue();
    }

    private static double real(Object value) {
        return value == null ? 0.0 : ((Number) value).doubleValue();
    }

    private static Point3D point(Object value) {
        return value == null ? Point3D.of(0, 0, 0) : (Point3D) value;
    }

    /** The handle of a named value holding a {@link DwgHandleRef}, 0 when there is none. */
    static long handle(ValueHolder record, String name) {
        Object value = record.value(name);
        return value instanceof DwgHandleRef ? ((DwgHandleRef) value).rawHandle() : 0;
    }

    /** One description of fields, run as reading or as writing. */
    abstract static class Io {
        final DwgVersion v;

        Io(DwgVersion v) {
            this.v = v;
        }

        /** The fields {@code specs} into or out of the named values of {@code record}. */
        abstract void fields(ValueHolder record, String... specs);

        /**
         * Handle references into or out of named values; {@code code} is the reference kind
         * written when nothing was recorded.
         */
        abstract void handles(ValueHolder record, int code, String... names);

        /** A bit the model does not hold (an unknown one): kept when read, written as kept. */
        abstract void keptBit();
    }

    static Io reading(BitStreamReader r, DwgVersion v, long self) {
        return new Io(v) {
            @Override
            void fields(ValueHolder record, String... specs) {
                read(record, r, specs);
            }

            @Override
            void handles(ValueHolder record, int code, String... names) {
                for (String name : names) {
                    record.setValue(name, r.readRef(self));
                }
            }

            @Override
            void keptBit() {
                r.keep(r.getInput().readBit() ? 1 : 0);
            }
        };
    }

    static Io writing(BitWriter w, DwgVersion v, long self) {
        return new Io(v) {
            @Override
            void fields(ValueHolder record, String... specs) {
                write(record, w, v, specs);
            }

            @Override
            void handles(ValueHolder record, int code, String... names) {
                for (String name : names) {
                    w.writeHandleReference(code, handle(record, name), self);
                }
            }

            @Override
            void keptBit() {
                w.writeBit(w.kept(0) != 0);
            }
        };
    }

    static Object read(String type, BitStreamReader r) {
        switch (type) {
            case "B":   return r.getInput().readBit();
            case "RC":  return r.readRawChar();
            case "BS":  return r.readBitShort();
            case "BL":  return r.readBitLong();
            case "BD":  return r.readBitDouble();
            case "RD":  return r.readRawDouble();
            case "RL":  return r.getInput().readRawLong();
            case "2BD": { double[] p = r.read2BitDouble(); return Point3D.of(p[0], p[1], 0); }
            case "2RD": { double[] p = r.read2RawDouble(); return Point3D.of(p[0], p[1], 0); }
            case "3BD": { double[] p = r.read3BitDouble(); return Point3D.of(p[0], p[1], p[2]); }
            case "CMC": return Colors.of(r.readCmColor());
            case "TV":  return r.readVariableText();
            case "X2":  return r.getInput().readBits(2);
            case "X4":  return r.getInput().readBits(4);
            default:    throw new IllegalArgumentException("unknown field type " + type);
        }
    }
}
