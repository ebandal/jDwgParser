package io.dwg.sections.objects;

import io.dwg.core.io.BitStreamReader;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;

/**
 * Decision (b) of the design (doc/records/design-version-neutral-model.md): a non-entity object
 * this library keeps as the bytes of another version, which cannot be put into the frame of the
 * version written ({@link ObjectEncoder#reframes}), is written as an ACAD_PROXY_OBJECT (spec
 * §20.4.90) instead of being left out: its class number, the drawing format of its data (the
 * DWG version numbers of spec chapter 27 for the version it was read from, and that file's
 * maintenance version), its data bits and string stream as they were, its own handles as they
 * were. Its common data (owner, reactors, extension dictionary, extended data) is the model's.
 * Not for R13/R14 (their proxies have no class number), for entities (they would need proxy
 * graphics), for objects that are proxies already, nor for an R2007+ object with strings written
 * into an earlier file (its strings are in its string stream, which that file has not). Not yet checked against a file: whether
 * AutoCAD reads the data of such a proxy in its drawing format.
 */
final class ProxyWrapper {

    /** The type code of ACAD_PROXY_OBJECT (§20.3). */
    static final int PROXY_OBJECT = 0x1F3;

    private ProxyWrapper() {
    }

    /** Whether {@code o}, read from a {@code from} file, is written into a {@code to} file as a proxy. */
    static boolean wraps(DwgObject o, DwgVersion from, DwgVersion to) {
        if (((AbstractDwgObject) o).rawData() == null || from == null || from == to || !to.from(DwgVersion.R2000)
                || o.rawTypeCode() < 500 || o.rawTypeCode() == PROXY_OBJECT || ObjectEncoder.reframes(o, from, to)) {
            return false;
        }
        boolean entity = o instanceof io.dwg.entities.DwgEntity
                || (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && ((io.dwg.entities.concrete.DwgGenericObject) o).isEntity());
        if (entity || (from.from(DwgVersion.R2010) && ((AbstractDwgObject) o).rawHandleStreamBits() < 0)) {
            return false;
        }
        if (from.from(DwgVersion.R2007) && !to.from(DwgVersion.R2007)) {
            // the strings of an R2007+ object are in its string stream, which an earlier file has
            // not: only an object without strings can go there
            try {
                return parse(((AbstractDwgObject) o).rawData(), from, ((AbstractDwgObject) o).rawHandleStreamBits(), o.handle())
                        .stringsFrom < 0;
            } catch (RuntimeException e) {
                return false;
            }
        }
        return true;
    }

    /** The DWG version number of spec chapter 27 (AC1012 19 ... AC1032 33). */
    static int versionNumber(DwgVersion v) {
        switch (v) {
            case R13: return 19;
            case R14: return 21;
            case R2000: return 23;
            case R2004: return 25;
            case R2007: return 27;
            case R2010: return 29;
            case R2013: return 31;
            default: return 33;
        }
    }

    /** Where the parts of a non-entity object's bytes are, in bits (§20.1). */
    static final class Parts {
        long dataFrom;
        long dataTo;
        long stringsFrom = -1;
        long stringsTo = -1;
        long handlesFrom;
        long handlesTo;
    }

    /** The parts of {@code raw}, the data of a non-entity object of a {@code v} file. */
    static Parts parse(byte[] raw, DwgVersion v, long handleStreamBits, long self) {
        BitStreamReader r = new BitStreamReader(new ByteBufferBitInput(raw), v);
        if (v.from(DwgVersion.R2010)) {
            r.readBOT();
        } else {
            r.readBitShort();
        }
        long bitSize = -1;
        if (v.from(DwgVersion.R2000) && !v.from(DwgVersion.R2010)) {
            bitSize = rawLong(r);
        }
        r.readHandle();
        for (int size = r.readBitShort(); size != 0; size = r.readBitShort()) {
            r.readHandle();
            r.seek(r.position() + 8L * (size & 0xFFFF));
        }
        if (!v.from(DwgVersion.R2000)) {
            bitSize = rawLong(r);
        }
        int reactors = r.readBitLong();
        boolean noXdic = v.from(DwgVersion.R2004) && r.getInput().readBit();
        if (v.from(DwgVersion.R2013)) {
            r.getInput().readBit();                         // has DS binary data
        }
        Parts p = new Parts();
        p.dataFrom = r.position();
        long all = 8L * raw.length;
        long handleStart = v.from(DwgVersion.R2010) ? all - handleStreamBits : bitSize;
        p.dataTo = handleStart;
        if (v.from(DwgVersion.R2007)) {
            // the string stream: its flag before the handles, its size before the flag (§20.1)
            p.dataTo = handleStart - 1;
            if (bit(raw, handleStart - 1)) {
                long at = handleStart - 17;
                long size = bits(raw, at, 8) | bits(raw, at + 8, 8) << 8;
                if ((size & 0x8000) != 0) {
                    at -= 16;
                    long high = bits(raw, at, 8) | bits(raw, at + 8, 8) << 8;
                    size = (size & 0x7FFF) | high << 15;
                }
                p.stringsTo = at;
                p.stringsFrom = at - size;
                p.dataTo = p.stringsFrom;
            }
        }
        r.seek(handleStart);
        r.readHandleReference(self);                        // owner
        for (int i = 0; i < reactors; i++) {
            r.readHandleReference(self);
        }
        if (!noXdic) {
            r.readHandleReference(self);
        }
        p.handlesFrom = r.position();
        long end = p.handlesFrom;
        while (end + 8 <= all) {                            // handles up to the padding
            long next = end + 8 + 8L * (bits(raw, end, 8) & 0xF);
            if (next > all) {
                break;
            }
            end = next;
        }
        p.handlesTo = end;
        return p;
    }

    private static long rawLong(BitStreamReader r) {
        long v = 0;
        for (int i = 0; i < 4; i++) {
            v |= (long) r.getInput().readBits(8) << (8 * i);
        }
        return v;
    }

    private static boolean bit(byte[] b, long at) {
        return ((b[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1) != 0;
    }

    private static long bits(byte[] b, long at, int n) {
        long v = 0;
        for (int i = 0; i < n; i++) {
            v = v << 1 | (bit(b, at + i) ? 1 : 0);
        }
        return v;
    }
}
