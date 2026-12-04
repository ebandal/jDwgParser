package io.dwg.sections.objects;

import io.dwg.core.io.BitWriter;
import io.dwg.core.io.EncodingRecord;
import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.util.Crc16;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.AbstractDwgObject;
import io.dwg.entities.DwgObject;
import io.dwg.sections.classes.DwgClassRegistry;

/**
 * Writes one object of the objects section (spec §20): the counterpart of how
 * {@link ObjectsSectionParser} reads an object. The object is framed as the parser reads it:
 * MS size of the data in bytes, the data (type, common header, the type's data, the handle
 * stream, padded to a byte), then the CRC (RS) of the size and the data.
 *
 * <p>R13–R2004 for now. Values the file encoded in a way of its choosing are written as the
 * {@link EncodingRecord} of the object says, when there is one.
 */
public final class ObjectEncoder {

    /** Seed of the object CRC (spec §2.14.1, as for the header section). */
    private static final int CRC_SEED = 0xC0C1;

    private final ObjectTypeResolver resolver;

    private final DwgClassRegistry classes;

    /** The classes of the file written (when they differ from those read, see {@link TypeCodes#classesFor}). */
    private DwgClassRegistry targetClasses;

    public ObjectEncoder(DwgClassRegistry classes) {
        this.resolver = ObjectTypeResolver.defaultResolver(classes);
        this.classes = classes;
        this.targetClasses = classes;
    }

    /** The classes of the file written, when they are not those of the drawing read. */
    public void setTargetClasses(DwgClassRegistry classes) { this.targetClasses = classes; }

    /** {@code handle}, or 0 when that object is not written. */
    private static long written(long handle, ObjectWriteContext c) {
        return c.isLeftOut(handle) ? 0 : handle;
    }

    /**
     * Whether {@code o} can be written into a {@code v} file: its type is written, or it is kept
     * as bytes read from {@code v} (or from a version not known).
     */
    public boolean writes(DwgObject o, DwgVersion v, ObjectWriteContext c) {
        if (((AbstractDwgObject) o).rawData() != null) {
            return c.sourceVersion() == null || c.sourceVersion() == v || reframes(o, c.sourceVersion(), v)
                    || OwnData.converts(o, c.sourceVersion(), v) || ProxyWrapper.wraps(o, c.sourceVersion(), v);
        }
        return writes(o);
    }

    /** Whether {@code o}, read from a {@code from} file, is written into a {@code to} file as a proxy (decision (b)). */
    public static boolean wrapsAsProxy(DwgObject o, DwgVersion from, DwgVersion to) {
        return ProxyWrapper.wraps(o, from, to);
    }

    /** Whether objects of this type can be written. */
    public boolean writes(DwgObject o) {
        if (((AbstractDwgObject) o).rawData() != null) {
            return true;
        }
        ObjectReader codec = resolver.resolve(o.objectType().typeCode()).orElse(null);
        return codec != null && codec.writes();
    }

    /**
     * The bytes of {@code o} as stored in the objects section of a {@code v} file.
     *
     * @param record how the object was encoded when it was read from a {@code v} file; null for none
     */
    public byte[] encode(DwgObject o, DwgVersion v, EncodingRecord record, ObjectWriteContext c) throws Exception {
        EncodingRecord.Replay replay = record == null ? null : record.replay();
        int sizeWords = replay != null && replay.nextIs(EncodingRecord.MS) ? (int) replay.take(EncodingRecord.MS) : -1;
        c.handleStreamBits = -1;
        byte[] data = data(o, v, replay, c);

        BitWriter framed = new BitWriter(v);
        framed.writeModularShort(data.length, sizeWords);
        if (v.from(DwgVersion.R2010)) {
            // R2010+: the size of the handle stream in bits, with its padding (§20.1), shortest form
            if (c.handleStreamBits < 0) {
                throw new IllegalStateException("the handle stream of " + Long.toHexString(o.handle()) + " is not known");
            }
            framed.writeUnsignedModularChar(c.handleStreamBits);
        }
        framed.writeBytes(data);
        byte[] bytes = framed.toByteArray();
        framed.writeRawShort(Crc16.of(CRC_SEED, bytes, 0, bytes.length));
        return framed.toByteArray();
    }

    private byte[] data(DwgObject o, DwgVersion v, EncodingRecord.Replay replay, ObjectWriteContext c) throws Exception {
        byte[] raw = ((AbstractDwgObject) o).rawData();
        if (raw != null) {
            if (c.sourceVersion() != null && c.sourceVersion() != v) {
                if (reframes(o, c.sourceVersion(), v)) {
                    return reframe(raw, c.sourceVersion(), v, o.handle(), c);
                }
                if (OwnData.converts(o, c.sourceVersion(), v)) {
                    return converted(o, raw, v, c);
                }
                if (ProxyWrapper.wraps(o, c.sourceVersion(), v)) {
                    return proxy(o, raw, v, c);                // decision (b) of the design
                }
                // decision (a) of the design: left out and reported
                throw new UnsupportedOperationException("kept as the bytes of " + c.sourceVersion()
                        + ", which are not those of " + v);
            }
            if (v.from(DwgVersion.R2010)) {
                // the handle stream starts where the file said; the bytes are as stored
                c.handleStreamBits = ((AbstractDwgObject) o).rawHandleStreamBits();
            }
            return raw;                     // data this library does not read, kept as stored (same version)
        }
        ObjectReader codec = resolver.resolve(o.objectType().typeCode()).orElse(null);
        if (codec == null || !codec.writes()) {
            throw new UnsupportedOperationException(o.objectType() + " is not written yet");
        }
        BitWriter w = new BitWriter(v);
        w.setAbsoluteOwners(c.absoluteOwners(v));
        w.setReferencedNotHeld(c.referencedNotHeld(v));
        w.setTextCharset(c.charset);
        w.setReplay(replay);
        w.setAbsent(c::isLeftOut);
        w.setLoss(c::lose);
        c.bitSizeAt = -1;
        c.entity = false;
        c.noLinks = true;
        c.clearHandleSlots();
        if (v.from(DwgVersion.R2007)) {
            w.startStringStream();
        }
        int type = TypeCodes.forVersion(o, v, classes, targetClasses);
        if (v.from(DwgVersion.R2010)) {
            w.writeBOT(type);
        } else {
            w.writeBitShort(type);
        }
        java.util.List<io.dwg.entities.XDataRecord> eed = codec.extendedData(o, v, c);
        c.extendedData = eed == o.xData() ? null : eed;
        try {
            if (!codec.readsOwnHeader()) {
                EntityHeaderReader.writeObjectHeader(o, w, v, c);
            }
        } finally {
            c.extendedData = null;
        }
        codec.write(o, w, v, c);
        if (v.from(DwgVersion.R2007)) {
            w.endStringStreamInData();
        }
        if (c.bitSizeAt >= 0) {
            w.patchRawLong(c.bitSizeAt, w.position());        // the data starts at bit 0
        }
        long handleStart = w.position();
        writeCommonHandles(o, w, v, c);
        codec.writeHandles(o, w, v, c);
        int padding = (int) ((8 - (w.position() & 7)) & 7);
        if (padding > 0) {
            w.writeBits((int) w.kept(c.padding(v, padding)), padding);   // as the file had them
        }
        c.handleStreamBits = w.position() - handleStart;
        c.noteNulled(o.handle(), w.nulledReferences());
        return w.toByteArray();
    }

    /**
     * Counterpart of the common part of {@code ObjectsSectionParser.readHandleStream} (spec §20.1,
     * §20.4.2). Without a record the references get the codes of their kind: owners and reactors
     * soft pointers (4), the extension dictionary a hard owner (3), layer, line type and plot
     * style hard pointers (5). Not yet checked against a file for objects written without a record.
     */
    private static void writeCommonHandles(DwgObject o, BitWriter w, DwgVersion v, ObjectWriteContext c) {
        long self = o.handle();
        if (c.entity) {
            AbstractDwgEntity e = (AbstractDwgEntity) o;
            if (e.entityMode() == 0) {
                w.writeOwnerReference(handle(o.ownerHandle()), self);
            }
            for (DwgHandleRef reactor : c.written(o.reactorHandles())) {
                w.writeHandleReference(4, reactor.rawHandle(), self);
            }
            if (!v.from(DwgVersion.R2004) || !EntityHeaderReader.xdicMissing(o, c)) {
                w.writeHandleReference(3, written(c.extensionDictionary(o).map(DwgHandleRef::rawHandle).orElse(0L), c), self);
            }
            boolean r13r14 = !v.from(DwgVersion.R2000);
            if (r13r14) {
                // R13/R14: the layer and linetype come before the links
                w.writeHandleReference(5, handle(e.layerHandle()), self);
                if (c.r13LinetypeHandle != 0) {
                    w.writeHandleReference(5, c.r13LinetypeHandle, self);
                }
            }
            if (!c.noLinks) {
                long[] links = c.links(self);
                if (links == null) {
                    w.writeKeptHandleReference(4, self - 1, self);   // previous entity
                    w.writeKeptHandleReference(4, self + 1, self);   // next entity
                } else {
                    // from the model's order; the kept handles of the record are passed over. Soft
                    // pointers (§20.4.1) written as AutoCAD writes owners (BitWriter#writeOwnerReference)
                    w.writeOwnerReference(links[0], self);
                    w.kept(0);
                    w.writeOwnerReference(links[1], self);
                    w.kept(0);
                }
            }
            if (v.from(DwgVersion.R2010) && c.colorHandleInStream) {
                w.writeHandleReference(5, handle(e.colorHandle()), self);
            }
            if (!r13r14) {
                w.writeHandleReference(5, handle(e.layerHandle()), self);
                if (e.lineTypeFlags() == 3) {
                    w.writeHandleReference(5, handle(e.lineTypeHandle()), self);
                }
            }
            if (v.from(DwgVersion.R2007)) {
                if (e.materialFlags() == 3) {
                    w.writeHandleReference(5, handle(e.materialHandle()), self);
                }
                if (e.shadowFlags() == 3) {
                    w.writeHandleReference(5, handle(e.shadowHandle()), self);
                }
            }
            if (!r13r14 && e.plotStyleFlags() == 3) {
                w.writeHandleReference(5, handle(e.plotStyleHandle()), self);
            }
            if (v.from(DwgVersion.R2010)) {
                for (int i = 0; i < 3; i++) {
                    if (e.visualStyle(i) != null) {
                        w.writeHandleReference(5, handle(e.visualStyle(i)), self);
                    }
                }
            }
        } else {
            w.writeOwnerReference(handle(o.ownerHandle()), self);
            for (DwgHandleRef reactor : c.written(o.reactorHandles())) {
                w.writeHandleReference(4, reactor.rawHandle(), self);
            }
            if (!v.from(DwgVersion.R2004) || !EntityHeaderReader.xdicMissing(o, c)) {
                w.writeHandleReference(3, written(c.extensionDictionary(o).map(DwgHandleRef::rawHandle).orElse(0L), c), self);
            }
        }
    }

    /**
     * Whether the bytes of {@code o}, read from a {@code from} file, can be put into the frame of
     * a {@code to} file by {@link #reframe}: a non-entity object, both versions R2000 or R2004.
     */
    static boolean reframes(DwgObject o, DwgVersion from, DwgVersion to) {
        boolean entity = o instanceof io.dwg.entities.DwgEntity
                || (o instanceof io.dwg.entities.concrete.DwgGenericObject
                    && ((io.dwg.entities.concrete.DwgGenericObject) o).isEntity());
        String name = io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o) != null
                ? io.dwg.entities.concrete.DwgGenericEntity.classNameOf(o) : o.objectType().name();
        return !entity && SAME_DATA_R2000_R2004.contains(name)
                && (from == DwgVersion.R2000 || from == DwgVersion.R2004)
                && (to == DwgVersion.R2000 || to == DwgVersion.R2004);
    }

    /**
     * The classes kept as bytes whose own data is the same in R2000 and R2004 files: the 17
     * drawings of the samples saved in both versions have their 64 objects of these classes in
     * the same bits, each way. Not those of VISUALSTYLE, MLEADERSTYLE, ACDBSECTIONVIEWSTYLE and
     * ACDBDETAILVIEWSTYLE (476 objects), whose data AutoCAD writes otherwise per version; the
     * classes the samples do not have in both versions are not known either way.
     */
    private static final java.util.Set<String> SAME_DATA_R2000_R2004 = new java.util.HashSet<>(java.util.Arrays.asList(
            "ACAD_MATERIAL", "ACDBASSOC2DCONSTRAINTGROUP", "ACDBASSOCGEOMDEPENDENCY", "ACDBASSOCNETWORK",
            "ACDB_LEADEROBJECTCONTEXTDATA_CLASS", "IMAGEDEF", "IMAGEDEF_REACTOR", "RASTERVARIABLES"));

    /**
     * The data of a non-entity object kept as the bytes of a {@code from} file, in the common
     * frame of a {@code to} file (spec §20.1): R2004 adds the B "no extension dictionary" after
     * the number of reactors, and then has no extension dictionary handle. The type's own data
     * and handles are copied bit for bit (the spec gives them the same form in R2000 and R2004
     * for the types this library keeps as bytes: measured on the samples saved in both versions,
     * see doc/records). Reactors and an extension dictionary that are not written are left out.
     */
    static byte[] reframe(byte[] raw, DwgVersion from, DwgVersion to, long self, ObjectWriteContext c) {
        io.dwg.core.io.ByteBufferBitInput in = new io.dwg.core.io.ByteBufferBitInput(raw);
        io.dwg.core.io.BitStreamReader r = new io.dwg.core.io.BitStreamReader(in, from);
        r.readBitShort();                                   // type
        long sizeAt = r.position();
        long bitSize = 0;
        for (int i = 0; i < 4; i++) {
            bitSize |= (long) r.getInput().readBits(8) << (8 * i);     // RL, not byte aligned
        }
        r.readHandle();                                     // the object's handle
        for (int size = r.readBitShort(); size != 0; size = r.readBitShort()) {
            r.readHandle();                                 // application
            r.seek(r.position() + 8L * (size & 0xFFFF));
        }
        long reactorsAt = r.position();
        int reactors = r.readBitLong();
        boolean noXdic = from.from(DwgVersion.R2004) && r.getInput().readBit();
        long dataAt = r.position();

        // the handle stream: owner, reactors, extension dictionary, the type's handles
        r.seek(bitSize);
        r.readHandleReference(self);
        long[][] reactor = new long[reactors][];            // start, end of each in bits, handle
        for (int i = 0; i < reactors; i++) {
            long at = r.position();
            long h = r.readHandleReference(self);
            reactor[i] = new long[] {at, r.position(), h};
        }
        long xdicAt = r.position();
        long xdic = noXdic ? 0 : r.readHandleReference(self);
        long restAt = r.position();
        // the type's handles run up to the padding (fewer than 8 bits, too few for a handle)
        long end = restAt;
        long all = 8L * raw.length;
        while (end + 8 <= all) {
            int length = raw[(int) (end >>> 3)] & 0xFF;     // the code and length of the next handle
            if ((end & 7) != 0) {
                length = ((length << 8 | (end + 8 < all ? raw[(int) (end >>> 3) + 1] & 0xFF : 0)) >>> (8 - (end & 7))) & 0xFF;
            }
            long next = end + 8 + 8L * (length & 0xF);
            if (next > all) {
                break;
            }
            end = next;
        }

        boolean xdicGone = xdic == 0 || (c != null && c.isLeftOut(xdic));
        BitWriter w = new BitWriter(to);
        copy(raw, 0, reactorsAt, w);
        int kept = 0;
        for (long[] x : reactor) {
            if (c == null || !c.isLeftOut(x[2])) {
                kept++;
            }
        }
        w.writeBitLong(kept);
        if (to.from(DwgVersion.R2004)) {
            w.writeBit(xdicGone);
        }
        copy(raw, dataAt, bitSize, w);
        long newSize = w.position();
        copy(raw, bitSize, reactors > 0 ? reactor[0][0] : xdicAt, w);
        for (long[] x : reactor) {
            if (c == null || !c.isLeftOut(x[2])) {
                copy(raw, x[0], x[1], w);
            }
        }
        if (!to.from(DwgVersion.R2004) || !xdicGone) {
            if (!noXdic && (c == null || !c.isLeftOut(xdic))) {
                copy(raw, xdicAt, restAt, w);               // as it was
            } else {
                w.writeHandleReference(3, 0, self);         // none
            }
        }
        copy(raw, restAt, end, w);
        // the padding: ones (as all the samples' objects that have padding, measured on the
        // objects saved in both versions), unless the object had other bits there
        boolean ones = true;
        for (long at = end; at < all; at++) {
            ones &= ((raw[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1) != 0;
        }
        int padding = (int) ((8 - (w.position() & 7)) & 7);
        w.writeBits(ones ? (1 << padding) - 1 : 0, padding);
        w.patchRawLong(sizeAt, newSize);
        return w.toByteArray();
    }

    /**
     * {@code o}, kept as the bytes {@code raw} of another version, as an ACAD_PROXY_OBJECT (an
     * entity: ACAD_PROXY_ENTITY) of a {@code v} file (§20.4.90; see {@link ProxyWrapper}): the
     * common object (entity) data from the model,
     * the class number, the drawing format, B 0 (not DXF), the data bits as they were (R2007+:
     * its string stream as it was), the common handles from the model, the object's own handles
     * as they were.
     */
    private byte[] proxy(DwgObject o, byte[] raw, DwgVersion v, ObjectWriteContext c) {
        DwgVersion from = c.sourceVersion();
        ProxyWrapper.Parts p = ProxyWrapper.parts(o, from);
        boolean entity = o instanceof io.dwg.entities.concrete.DwgGenericEntity;
        BitWriter w = new BitWriter(v);
        w.setAbsoluteOwners(c.absoluteOwners(v));
        w.setReferencedNotHeld(c.referencedNotHeld(v));
        w.setTextCharset(c.charset);
        w.setAbsent(c::isLeftOut);
        w.setLoss(c::lose);
        c.bitSizeAt = -1;
        c.entity = false;
        c.noLinks = true;
        c.clearHandleSlots();
        if (v.from(DwgVersion.R2007)) {
            w.startStringStream();
        }
        int type = entity ? ProxyWrapper.PROXY_ENTITY : ProxyWrapper.PROXY_OBJECT;
        if (v.from(DwgVersion.R2010)) {
            w.writeBOT(type);
        } else {
            w.writeBitShort(type);
        }
        if (entity) {
            EntityHeaderReader.writeEntityStart(o, w, v, c);
        } else {
            EntityHeaderReader.writeObjectHeader(o, w, v, c);
        }
        w.writeBitLong(o.rawTypeCode());                        // the class number
        int version = ProxyWrapper.versionNumber(from);
        if (v.from(DwgVersion.R2018)) {
            w.writeBitLong(version);
            w.writeBitLong(c.sourceMaintenance());
        } else {
            w.writeBitLong(version | c.sourceMaintenance() << 16);
        }
        w.writeBit(false);                                      // the data is not in DXF form
        copy(raw, p.dataFrom, p.dataTo, w);
        if (v.from(DwgVersion.R2007)) {
            if (p.stringsFrom >= 0) {
                copy(raw, p.stringsFrom, p.stringsTo, w.stringStream());
            }
            w.endStringStreamInData();
        }
        if (c.bitSizeAt >= 0) {
            w.patchRawLong(c.bitSizeAt, w.position());
        }
        long handleStart = w.position();
        writeCommonHandles(o, w, v, c);
        copy(raw, p.handlesFrom, p.handlesTo, w);
        int padding = (int) ((8 - (w.position() & 7)) & 7);
        w.writeBits(c.padding(v, padding), padding);        // proxies: not yet checked against a file
        c.handleStreamBits = w.position() - handleStart;
        c.noteNulled(o.handle(), w.nulledReferences());
        return w.toByteArray();
    }

    /**
     * {@code o}, kept as the bytes {@code raw} of another version, as an object of its class in a
     * {@code v} file, its own data put into the form of {@code v} by {@link OwnData}: the common
     * object data and handles from the model, the object's own handles as they were.
     */
    private byte[] converted(DwgObject o, byte[] raw, DwgVersion v, ObjectWriteContext c) {
        DwgVersion from = c.sourceVersion();
        ProxyWrapper.Parts p = ProxyWrapper.parts(o, from);
        BitWriter w = new BitWriter(v);
        w.setAbsoluteOwners(c.absoluteOwners(v));
        w.setReferencedNotHeld(c.referencedNotHeld(v));
        w.setTextCharset(c.charset);
        w.setAbsent(c::isLeftOut);
        w.setLoss(c::lose);
        c.bitSizeAt = -1;
        c.entity = false;
        c.noLinks = true;
        c.clearHandleSlots();
        if (v.from(DwgVersion.R2007)) {
            w.startStringStream();
        }
        int type = TypeCodes.forVersion(o, v, classes, targetClasses);
        if (v.from(DwgVersion.R2010)) {
            w.writeBOT(type);
        } else {
            w.writeBitShort(type);
        }
        if (o instanceof io.dwg.entities.concrete.DwgGenericEntity) {
            EntityHeaderReader.writeEntityStart(o, w, v, c);
        } else {
            java.util.List<io.dwg.entities.XDataRecord> eed = OwnData.extendedData(o, v, c);
            c.extendedData = eed == o.xData() ? null : eed;
            try {
                EntityHeaderReader.writeObjectHeader(o, w, v, c);
            } finally {
                c.extendedData = null;
            }
        }
        OwnData.write(o, from, v, w, c);
        if (v.from(DwgVersion.R2007)) {
            w.endStringStreamInData();
        }
        if (c.bitSizeAt >= 0) {
            w.patchRawLong(c.bitSizeAt, w.position());
        }
        long handleStart = w.position();
        writeCommonHandles(o, w, v, c);
        copy(raw, p.handlesFrom, p.handlesTo, w);
        int padding = (int) ((8 - (w.position() & 7)) & 7);
        w.writeBits(c.padding(v, padding), padding);
        c.handleStreamBits = w.position() - handleStart;
        c.noteNulled(o.handle(), w.nulledReferences());
        return w.toByteArray();
    }

    /** The bits {@code from} to {@code to} of {@code b} onto {@code w}. */
    private static void copy(byte[] b, long from, long to, BitWriter w) {
        for (long at = from; at < to; ) {
            int n = (int) Math.min(32, to - at);
            int v = 0;
            for (int i = 0; i < n; i++, at++) {
                v = v << 1 | ((b[(int) (at >>> 3)] >>> (7 - (at & 7))) & 1);
            }
            w.writeBits(v, n);
        }
    }

    static long handle(DwgHandleRef ref) {
        return ref == null ? 0 : ref.rawHandle();
    }
}
