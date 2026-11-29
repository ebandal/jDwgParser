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

    public ObjectEncoder(DwgClassRegistry classes) {
        this.resolver = ObjectTypeResolver.defaultResolver(classes);
    }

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
            return c.sourceVersion() == null || c.sourceVersion() == v;
        }
        return writes(o);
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
        if (v.from(DwgVersion.R2007)) {
            throw new UnsupportedOperationException("objects of " + v + " are not written yet");
        }
        EncodingRecord.Replay replay = record == null ? null : record.replay();
        int sizeWords = replay != null && replay.nextIs(EncodingRecord.MS) ? (int) replay.take(EncodingRecord.MS) : -1;
        byte[] data = data(o, v, replay, c);

        BitWriter framed = new BitWriter(v);
        framed.writeModularShort(data.length, sizeWords);
        framed.writeBytes(data);
        byte[] bytes = framed.toByteArray();
        framed.writeRawShort(Crc16.of(CRC_SEED, bytes, 0, bytes.length));
        return framed.toByteArray();
    }

    private byte[] data(DwgObject o, DwgVersion v, EncodingRecord.Replay replay, ObjectWriteContext c) throws Exception {
        byte[] raw = ((AbstractDwgObject) o).rawData();
        if (raw != null) {
            if (c.sourceVersion() != null && c.sourceVersion() != v) {
                // decision (a) of the design: left out and reported; wrapping it in a proxy is to do
                throw new UnsupportedOperationException("kept as the bytes of " + c.sourceVersion()
                        + ", which are not those of " + v);
            }
            return raw;                     // data this library does not read, kept as stored (same version)
        }
        ObjectReader codec = resolver.resolve(o.objectType().typeCode()).orElse(null);
        if (codec == null || !codec.writes()) {
            throw new UnsupportedOperationException(o.objectType() + " is not written yet");
        }
        BitWriter w = new BitWriter(v);
        w.setTextCharset(c.charset);
        w.setReplay(replay);
        w.setAbsent(c::isLeftOut);
        c.bitSizeAt = -1;
        c.entity = false;
        c.noLinks = true;
        c.handleSlots().clear();
        w.writeBitShort(o.rawTypeCode());
        if (!codec.readsOwnHeader()) {
            EntityHeaderReader.writeObjectHeader(o, w, v, c);
        }
        codec.write(o, w, v, c);
        if (c.bitSizeAt >= 0) {
            w.patchRawLong(c.bitSizeAt, w.position());        // the data starts at bit 0
        }
        writeCommonHandles(o, w, v, c);
        codec.writeHandles(o, w, v, c);
        int padding = (int) ((8 - (w.position() & 7)) & 7);
        if (padding > 0) {
            w.writeBits((int) w.kept(0), padding);   // as the file had them; zeros otherwise
        }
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
                w.writeHandleReference(4, handle(o.ownerHandle()), self);
            }
            for (DwgHandleRef reactor : c.written(o.reactorHandles())) {
                w.writeHandleReference(4, reactor.rawHandle(), self);
            }
            if (!v.from(DwgVersion.R2004) || !EntityHeaderReader.xdicMissing(o, c)) {
                w.writeHandleReference(3, written(o.xDicHandle().map(DwgHandleRef::rawHandle).orElse(0L), c), self);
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
                    // from the model's order; the kept handles of the record are passed over
                    w.writeHandleReference(4, links[0], self);
                    w.kept(0);
                    w.writeHandleReference(4, links[1], self);
                    w.kept(0);
                }
            }
            if (!r13r14) {
                w.writeHandleReference(5, handle(e.layerHandle()), self);
                if (e.lineTypeFlags() == 3) {
                    w.writeHandleReference(5, handle(e.lineTypeHandle()), self);
                }
            }
            if (!r13r14 && e.plotStyleFlags() == 3) {
                w.writeHandleReference(5, handle(e.plotStyleHandle()), self);
            }
        } else {
            w.writeHandleReference(4, handle(o.ownerHandle()), self);
            for (DwgHandleRef reactor : c.written(o.reactorHandles())) {
                w.writeHandleReference(4, reactor.rawHandle(), self);
            }
            if (!v.from(DwgVersion.R2004) || !EntityHeaderReader.xdicMissing(o, c)) {
                w.writeHandleReference(3, written(o.xDicHandle().map(DwgHandleRef::rawHandle).orElse(0L), c), self);
            }
        }
    }

    static long handle(DwgHandleRef ref) {
        return ref == null ? 0 : ref.rawHandle();
    }
}
