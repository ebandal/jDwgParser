package io.dwg.sections.objects;

import io.dwg.core.io.BitInput;
import io.dwg.core.io.BitStreamReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.entities.AbstractDwgTableRecord;

/**
 * Reads the common start of objects and entities, after the object type.
 *
 * <p>Spec §20.1 (objects) and §20.2 / §20.4.1 (entities):
 * <pre>
 *   R2000–R2007  RL  size of the object data in bits (R2010+ give the handle stream size
 *                    before the type instead)
 *                H   the object's handle
 *                EED (chapter 28): repeated BS length, application handle, length bytes,
 *                    until a length of 0
 *   objects:     R13–R14 RL size in bits, BL reactor count, R2004+ B XDic missing,
 *                R2013+ B has DS binary data
 *   entities:    the common entity data, see {@link #readCommonEntityData}
 * </pre>
 * The data is a bit stream: raw bytes are read at the current bit position. The values the
 * handle stream needs later are kept in {@link ObjectHeaderData}.
 */
public class EntityHeaderReader {

    /** The bit of the R2007+ table record flags that marks an xref-dependent record. */
    private static final int XREF_DEPENDENT_R2007 = 256;

    /** Reads the object data size (R2000–R2007), the handle and the EED. */
    public static void readEntityHeader(BitStreamReader r, DwgVersion v) throws Exception {
        BitInput input = r.getInput();
        ObjectHeaderData header = ObjectHeaderData.of(r);
        if (v.from(DwgVersion.R2000) && !v.from(DwgVersion.R2010)) {
            header.bitSize = readRawLong(input) & 0xFFFFFFFFL;
        }
        r.readHandleReference(0);                  // the object's own handle, known from the object map
        readExtendedData(r, header);
    }

    /**
     * EED (chapter 28): BS length, application handle, then length bytes; ends at length 0.
     * The bytes are kept in {@link ObjectHeaderData#extendedData} and decoded later.
     */
    private static void readExtendedData(BitStreamReader r, ObjectHeaderData header) {
        BitInput input = r.getInput();
        for (int length = r.readBitShort(); length > 0 && length <= 0x7FFF; length = r.readBitShort()) {
            long appHandle = r.readHandleReference(0);
            byte[] data = new byte[length];
            for (int i = 0; i < length; i++) {
                data[i] = (byte) input.readBits(8);
            }
            header.extendedData.add(new ObjectHeaderData.ExtendedData(appHandle, data));
            if (r.record() != null) {
                r.record().addBytes(io.dwg.core.io.EncodingRecord.EED_BYTES, data);
            }
        }
    }

    /** Reads the common start of a non-entity object (§20.1), up to its own data. */
    public static void readObjectHeader(BitStreamReader r, DwgVersion v) throws Exception {
        readEntityHeader(r, v);
        BitInput input = r.getInput();
        ObjectHeaderData header = ObjectHeaderData.of(r);
        if (v.from(DwgVersion.R13) && !v.from(DwgVersion.R2000)) {
            header.bitSize = readRawLong(input) & 0xFFFFFFFFL;
        }
        header.numReactors = r.readBitLong();
        if (v.from(DwgVersion.R2004)) {
            header.xdicMissing = input.readBit();
        }
        if (v.from(DwgVersion.R2013)) {
            header.hasDataStoreData = input.readBit();     // has DS binary data
        }
    }

    /**
     * Reads the flags after the name of a table record (LAYER, BLOCK_HEADER, ...). Spec
     * (e.g. §20.4.54): 64-flag (B), xref index + 1 (BS), xdep (B). R2007+ files hold only one
     * BS, which the specification does not describe; read as it describes, the R2007+ samples no
     * longer agree with their R2000 counterparts. Measured on the samples: the BS is 256 for
     * each of the 78 xref-dependent records (names with '|', an xref block handle) and 0 for all
     * others, also for those whose R2000 copy has the 64-flag set. So R2007+ files give only the
     * xref-dependent flag; the 64-flag is false and the xref index -1 there.
     */
    public static void readTableRecordFlags(BitStreamReader r, DwgVersion v, AbstractDwgTableRecord record) {
        if (v.from(DwgVersion.R2007)) {
            int flags = (int) r.keep(r.readBitShort());    // kept: the model has only the one flag
            record.setXrefDependent((flags & XREF_DEPENDENT_R2007) != 0);
            return;
        }
        record.setReferenced(r.getInput().readBit());
        record.setXrefIndex(r.readBitShort() - 1);
        record.setXrefDependent(r.getInput().readBit());
    }

    /**
     * Counterpart of {@link #readTableRecordFlags}. R2007+: the BS as read while its xref flag is
     * the model's; otherwise 256 or 0 (as the samples have them).
     */
    public static void writeTableRecordFlags(io.dwg.core.io.BitWriter w, DwgVersion v, AbstractDwgTableRecord record) {
        if (v.from(DwgVersion.R2007)) {
            int derived = record.isXrefDependent() ? XREF_DEPENDENT_R2007 : 0;
            long kept = w.peekKept(1, -1);
            w.writeBitShort(kept >= 0 && ((kept & XREF_DEPENDENT_R2007) != 0) == record.isXrefDependent()
                    ? (int) kept : derived);
            w.kept(0);
            return;
        }
        // R2007+ files do not hold the 64-flag; every table record of the R13-R2004 samples has it set
        w.writeBit(record.isReferenced() || w.referencedNotHeld());
        w.writeBitShort(record.xrefIndex() + 1);
        w.writeBit(record.isXrefDependent());
    }

    /** Counterpart of {@link #readTableRecordName}. */
    public static void writeTableRecordName(io.dwg.core.io.BitWriter w, DwgVersion v, AbstractDwgTableRecord record) {
        w.writeVariableText(record.name());
        writeTableRecordFlags(w, v, record);
    }

    /** Reads the name (TV) of a table record and the flags that follow it. */
    public static void readTableRecordName(BitStreamReader r, DwgVersion v, AbstractDwgTableRecord record) {
        record.setName(r.readVariableText());
        readTableRecordFlags(r, v, record);
    }

    /**
     * Reads the common entity data of §20.4.1 that follows the EED, into
     * {@link ObjectHeaderData}. Two points the table leaves open are settled by the sample
     * files (R2004+ files render like their R2000 counterparts only this way): Nolinks is present
     * only up to R2000, and R2010+ have three visual style bits before the invisibility (the
     * handle data of §20.4.2 refers to them).
     */
    public static void readCommonEntityData(BitStreamReader r, DwgVersion v) throws Exception {
        BitInput input = r.getInput();
        ObjectHeaderData header = ObjectHeaderData.of(r);
        header.entity = true;
        boolean r13r14 = v.from(DwgVersion.R13) && !v.from(DwgVersion.R2000);

        if (input.readBit()) {                     // graphic present
            long size = v.from(DwgVersion.R2010) ? r.readBitLongLong() : readRawLong(input);
            byte[] graphics = new byte[r.count(size, 8)];
            for (int i = 0; i < graphics.length; i++) {
                graphics[i] = (byte) input.readBits(8);
            }
            header.graphicData = graphics;
        }
        if (r13r14) {
            header.bitSize = readRawLong(input) & 0xFFFFFFFFL;
        }
        header.entMode = input.readBits(2);
        header.numReactors = r.readBitLong();
        if (r13r14) {
            header.isByLayerLinetype = input.readBit();
        }
        if (v.from(DwgVersion.R2004)) {
            header.xdicMissing = input.readBit();
        }
        if (v.from(DwgVersion.R13) && !v.from(DwgVersion.R2004)) {
            header.noLinks = r.keep(input.readBit() ? 1 : 0) == 1;     // a layout value, not in the model
        }
        if (v.from(DwgVersion.R2013)) {
            header.hasDataStoreData = input.readBit();     // has DS binary data
        }
        if (v.from(DwgVersion.R2004)) {
            readEncColor(r, v, header);
        } else if (v.from(DwgVersion.R13)) {
            header.colorIndex = r.readBitShort();
        }
        if (v.from(DwgVersion.R13)) {
            header.linetypeScale = r.readBitDouble();
        }
        if (v.from(DwgVersion.R2000)) {
            header.linetypeFlags = input.readBits(2);
            header.plotStyleFlags = input.readBits(2);
        }
        if (v.from(DwgVersion.R2007)) {
            header.materialFlags = input.readBits(2);
            header.shadowFlags = input.readBits(8);
        }
        if (v.from(DwgVersion.R2010)) {
            header.hasFullVisualStyle = input.readBit();
            header.hasFaceVisualStyle = input.readBit();
            header.hasEdgeVisualStyle = input.readBit();
        }
        if (v.from(DwgVersion.R13)) {
            header.invisible = r.readBitShort();
        }
        if (v.from(DwgVersion.R2000)) {
            header.lineWeight = input.readBits(8);
        }
    }

    // --- writing: the counterparts of the methods above, value for value in the same order ---

    /** Counterpart of {@link #readEntityHeader}: the RL size (filled in later), the handle, the EED. */
    public static void writeEntityHeader(io.dwg.entities.DwgObject o, io.dwg.core.io.BitWriter w, DwgVersion v,
                                         ObjectWriteContext c) {
        if (v.from(DwgVersion.R2000) && !v.from(DwgVersion.R2010)) {
            c.bitSizeAt = w.position();
            w.writeRawLong(0);
        }
        w.writeHandleReference(0, o.handle(), 0);
        ExtendedDataEncoder.write(o, w, v, c);
    }

    /** {@link #writeEntityHeader} and {@link #writeCommonEntityData}: the start of every entity. */
    public static void writeEntityStart(io.dwg.entities.DwgObject o, io.dwg.core.io.BitWriter w, DwgVersion v,
                                        ObjectWriteContext c) {
        writeEntityHeader(o, w, v, c);
        writeCommonEntityData((io.dwg.entities.AbstractDwgEntity) o, w, v, c);
    }

    /** Counterpart of {@link #readObjectHeader}. */
    public static void writeObjectHeader(io.dwg.entities.DwgObject o, io.dwg.core.io.BitWriter w, DwgVersion v,
                                         ObjectWriteContext c) {
        writeEntityHeader(o, w, v, c);
        if (v.from(DwgVersion.R13) && !v.from(DwgVersion.R2000)) {
            c.bitSizeAt = w.position();
            w.writeRawLong(0);
        }
        w.writeBitLong(c.written(o.reactorHandles()).size());
        if (v.from(DwgVersion.R2004)) {
            w.writeBit(xdicMissing(o, c));
        }
        if (v.from(DwgVersion.R2013)) {
            w.writeBit(((io.dwg.entities.AbstractDwgObject) o).hasDataStoreData());   // has DS binary data
        }
    }

    /** Counterpart of {@link #readCommonEntityData}; R13–R2004 for now. */
    public static void writeCommonEntityData(io.dwg.entities.AbstractDwgEntity e, io.dwg.core.io.BitWriter w,
                                             DwgVersion v, ObjectWriteContext c) {
        c.entity = true;
        if (v.from(DwgVersion.R2004)) {
            writeCommonEntityData2004(e, w, v, c);
            return;
        }
        boolean r13r14 = !v.from(DwgVersion.R2000);
        byte[] graphics = ProxyGraphics.forVersion(e.graphicData(), c.sourceVersion(), v, c.charset);   // chapter 29
        w.writeBit(graphics != null);
        if (graphics != null) {
            w.writeRawLong(graphics.length);
            w.writeBytes(graphics);
        }
        if (r13r14) {
            c.bitSizeAt = w.position();            // the RL size in bits, filled in like that of writeEntityHeader
            w.writeRawLong(0);
        }
        w.writeBits(e.entityMode(), 2);
        w.writeBitLong(c.written(e.reactorHandles()).size());
        if (r13r14) {
            // R13/R14 have a linetype handle unless by layer (R2000+: the two linetype flags; by
            // block and continuous are then the handles of those linetypes)
            long lt = c.r13Linetype(e.lineTypeFlags(), e.lineTypeHandle() == null ? 0 : e.lineTypeHandle().rawHandle());
            if (lt == 0 && e.lineTypeFlags() != 0) {
                c.lose("linetype (no record for flags " + e.lineTypeFlags() + "; written by layer)");
            }
            c.r13LinetypeHandle = lt;
            w.writeBit(lt == 0);
            // R2000+ values that R13/R14 do not have (lineweight 29 is taken as by layer: not yet checked)
            boolean fromR2000 = c.sourceVersion() == null || c.sourceVersion().from(DwgVersion.R2000);
            if (fromR2000 && (int) e.lineWeight() != 29) {
                c.lose("lineweight");
            }
            if (fromR2000 && e.plotStyleFlags() != 0) {
                c.lose("plot style");
            }
        }
        // Nolinks: 1 when the previous and next entity are not stored but are the handles before
        // and after this one. With the links of the context it is set only where they are (and
        // where the record had it); without them the record decides (1 without a record).
        long[] links = c.links(e.handle());
        if (links == null) {
            c.noLinks = w.kept(1) == 1;
        } else {
            boolean possible = links[0] == e.handle() - 1 && links[1] == e.handle() + 1;
            c.noLinks = w.kept(possible ? 1 : 0) == 1 && possible;
        }
        w.writeBit(c.noLinks);
        // a CMC of R13–R2000 holds the color index only (§2.11); what the ENC of R2004+ adds is lost
        w.writeBitShort(e.color() == null ? 256 : e.color().getColorIndex());
        if (e.color() != null && e.color().getColorType() != 0) {
            c.lose("entity color RGB (written as its color index)");
        }
        if (e.transparency() != null) {
            c.lose("entity transparency");
        }
        if (e.colorHandle() != null && e.colorHandle().rawHandle() != 0) {
            c.lose("entity color book color");
        }
        w.writeBitDouble(e.lineTypeScale());
        if (!r13r14) {
            w.writeBits(e.lineTypeFlags(), 2);
            w.writeBits(e.plotStyleFlags(), 2);
        }
        w.writeBitShort(e.invisibility());
        if (!r13r14) {
            w.writeRawChar((int) e.lineWeight());
        }
    }

    /**
     * The common entity data of R2004 (§20.4.1): as R2000 without Nolinks (there are no links),
     * with the XDic missing bit and the ENC color.
     */
    private static void writeCommonEntityData2004(io.dwg.entities.AbstractDwgEntity e, io.dwg.core.io.BitWriter w,
                                                  DwgVersion v, ObjectWriteContext c) {
        c.noLinks = true;
        byte[] graphics = ProxyGraphics.forVersion(e.graphicData(), c.sourceVersion(), v, c.charset);   // chapter 29
        w.writeBit(graphics != null);
        if (graphics != null) {
            if (v.from(DwgVersion.R2010)) {
                w.writeBitLongLong(graphics.length);    // BLL from R2010
            } else {
                w.writeRawLong(graphics.length);
            }
            w.writeBytes(graphics);
        }
        w.writeBits(e.entityMode(), 2);
        w.writeBitLong(c.written(e.reactorHandles()).size());
        w.writeBit(xdicMissing(e, c));
        if (v.from(DwgVersion.R2013)) {
            w.writeBit(e.hasDataStoreData());      // has DS binary data
        }
        writeEncColor(e, w, v, c);
        w.writeBitDouble(e.lineTypeScale());
        w.writeBits(e.lineTypeFlags(), 2);
        w.writeBits(e.plotStyleFlags(), 2);
        if (v.from(DwgVersion.R2007)) {
            w.writeBits(e.materialFlags(), 2);
            w.writeRawChar(e.shadowFlags());
        }
        if (v.from(DwgVersion.R2010)) {
            for (int i = 0; i < 3; i++) {
                w.writeBit(e.visualStyle(i) != null);
            }
        }
        w.writeBitShort(e.invisibility());
        w.writeRawChar((int) e.lineWeight());
    }

    /**
     * ENC color of R2004+ (§2.11): a BS whose high byte holds flags. 0x20: a transparency BL
     * follows; 0x80: an RGB value (BL) follows; 0x40: the color has an AcDbColor handle.
     * Not in the specification, and not yet checked against a file: the
     * transparency is read before the RGB value, there is no RGB value when 0x40 is set, and
     * R2004–R2007 files are read as having the color handle in the data stream.
     */
    private static void readEncColor(BitStreamReader r, DwgVersion v, ObjectHeaderData header) {
        int value = r.readBitShort();
        int flags = (int) r.keep((value >> 8) & 0xFF);   // kept: the model gives them, but not every bit
        int transparency = 0;
        int rgb = 0;
        long handle = 0;
        if ((flags & 0x20) != 0) {
            transparency = r.readBitLong();
        }
        if ((flags & 0x40) != 0) {
            if (!v.from(DwgVersion.R2010)) {
                handle = r.readHandleReference(0); // color handle
            }
        } else if ((flags & 0x80) != 0) {
            rgb = r.readBitLong();
        }
        if (header != null) {
            header.colorIndex = value & 0x1FF;
            header.colorFlags = flags;
            header.colorRgb = rgb;
            header.transparency = (flags & 0x20) != 0 ? Integer.valueOf(transparency) : null;
            header.colorHandle = handle;
        }
    }

    /**
     * Counterpart of {@link #readEncColor}. Without a record the flags come from the model:
     * 0x80 for a color with an RGB value, 0x40 (and 0x80) for one with an AcDbColor, 0x20 for a
     * transparency. Not yet checked against a file for entities written without a record.
     */
    private static void writeEncColor(io.dwg.entities.AbstractDwgEntity e, io.dwg.core.io.BitWriter w, DwgVersion v,
                                      ObjectWriteContext c) {
        io.dwg.core.type.CmColor color = e.color();
        int index = color == null ? 256 : color.getColorIndex();
        boolean complex = color != null && color.getColorType() != 0;
        long handle = e.colorHandle() == null ? 0 : e.colorHandle().rawHandle();
        int derived = (handle != 0 ? 0xC0 : complex ? 0x80 : 0) | (e.transparency() != null ? 0x20 : 0)
                | (index >> 8);
        int flags = (int) w.peekKept(1, derived);
        w.writeBitShort(flags << 8 | (index & 0xFF));
        w.kept(0);
        if ((flags & 0x20) != 0) {
            w.writeBitLong(e.transparency() == null ? 0 : e.transparency());
        }
        c.colorHandleInStream = false;
        if ((flags & 0x40) != 0) {
            if (!v.from(DwgVersion.R2010)) {
                w.writeHandleReference(5, handle, e.handle());
            } else {
                c.colorHandleInStream = true;      // R2010+: in the handle stream
            }
        } else if ((flags & 0x80) != 0) {
            w.writeBitLong((color == null ? 0 : (color.getColorType() & 0xFF) << 24) | (color == null ? 0 : color.getRgb() & 0xFFFFFF));
        }
    }

    /**
     * Whether the R2004+ "XDic missing" bit is set for {@code o}: it has no extension
     * dictionary, or that one is not written.
     */
    static boolean xdicMissing(io.dwg.entities.DwgObject o, ObjectWriteContext c) {
        if (!c.extensionDictionary(o).isPresent()) {
            return true;
        }
        long h = c.extensionDictionary(o).get().rawHandle();
        // a null one (R13-R2000 objects without one have it) is missing: no R2004+ sample object
        // has a null extension dictionary handle (69,600 of them)
        return h == 0 || c.isLeftOut(h);
    }

    /**
     * Skips a handle reference (§2.13): a byte with the code (high nibble) and the number of
     * handle bytes (low nibble), then those bytes.
     */
    public static void readHandle(BitInput input) {
        int count = input.readBits(8) & 0x0F;
        for (int i = 0; i < count; i++) {
            input.readBits(8);
        }
    }

    /** Reads a raw double (RD): 8 bytes, least significant first. */
    public static double readRawDouble(BitInput input) {
        long bits = 0;
        for (int i = 0; i < 8; i++) {
            bits |= (long) (input.readBits(8) & 0xFF) << (8 * i);
        }
        return Double.longBitsToDouble(bits);
    }

    /**
     * Skips the part of a multi-line ATTRIB or ATTDEF (R2018+) that holds an embedded MTEXT,
     * written from spec §20.4.4:
     * <ol>
     *   <li>all fields of an MTEXT entity, starting from the entity mode: the common entity data
     *       of §20.4.1 from Entmode on, then the MTEXT fields of §20.4.46;</li>
     *   <li>annotative data size (BS); if greater than zero, that many bytes and an unknown BS
     *       (the registered application handle listed with them is in the handle stream).</li>
     * </ol>
     * Handles (the MTEXT style, the registered application) are in the handle stream in R2018
     * files, so none is read here. Not yet checked against a file: none of the samples has a
     * multi-line attribute.
     */
    public static void skipMTextEmbedded(BitStreamReader r, DwgVersion v) throws Exception {
        skipMTextBeforeText(r, v);
        r.readVariableText();              // text (TV)
        skipMTextAfterText(r, v);
    }

    /** {@link #skipMTextEmbedded} up to the text: the entity data from the entity mode on and the MTEXT fields before the text. */
    public static void skipMTextBeforeText(BitStreamReader r, DwgVersion v) throws Exception {
        BitInput input = r.getInput();

        // common entity data, from Entmode on (§20.4.1)
        input.readBits(2);                 // entmode (BB)
        r.readBitLong();                   // number of reactors (BL)
        input.readBit();                   // XDic missing flag (B)
        input.readBit();                   // has DS binary data (B), R2013+
        readEncColor(r, v, null);          // color (ENC)
        r.readBitDouble();                 // linetype scale (BD)
        input.readBits(2);                 // linetype flags (BB)
        input.readBits(2);                 // plotstyle flags (BB)
        input.readBits(2);                 // material flags (BB)
        input.readBits(8);                 // shadow flags (RC)
        input.readBits(3);                 // full, face and edge visual style flags (B x3), R2010+
        r.readBitShort();                  // invisibility (BS)
        input.readBits(8);                 // lineweight (RC)

        // MTEXT fields (§20.4.46)
        r.read3BitDouble();                // insertion point (3BD)
        r.read3BitDouble();                // extrusion (3BD)
        r.read3BitDouble();                // x-axis direction (3BD)
        r.readBitDouble();                 // rectangle width (BD)
        r.readBitDouble();                 // rectangle height (BD)
        r.readBitDouble();                 // text height (BD)
        r.readBitShort();                  // attachment (BS)
        r.readBitShort();                  // drawing direction (BS)
        r.readBitDouble();                 // extents height (BD)
        r.readBitDouble();                 // extents width (BD)
    }

    /**
     * {@link #skipMTextEmbedded} after the text: the MTEXT fields after it and the annotative
     * data. Returns whether there was annotative data.
     */
    public static boolean skipMTextAfterText(BitStreamReader r, DwgVersion v) throws Exception {
        BitInput input = r.getInput();
        r.readBitShort();                  // line spacing style (BS)
        r.readBitDouble();                 // line spacing factor (BD)
        input.readBit();                   // unknown bit (B)
        int background = r.readBitLong();  // background flags (BL)
        if ((background & 0x11) != 0) {    // 0x01, or 0x10 (text frame) in R2018
            r.readBitLong();               // background scale factor (BL)
            r.readCmColor();               // background color (CMC)
            r.readBitLong();               // background transparency (BL)
        }
        boolean notAnnotative = input.readBit();
        if (notAnnotative) {
            r.readBitShort();              // version (BS)
            input.readBit();               // default flag (B)
            r.readBitLong();               // attachment point (BL)
            r.read3BitDouble();            // x-axis direction (3BD)
            r.read3BitDouble();            // insertion point (3BD)
            r.readBitDouble();             // rectangle width (BD)
            r.readBitDouble();             // rectangle height (BD)
            r.readBitDouble();             // extents width (BD)
            r.readBitDouble();             // extents height (BD)
            int columnType = r.readBitShort();
            if (columnType != 0) {
                int heightCount = r.readBitLong();
                r.readBitDouble();         // column width (BD)
                r.readBitDouble();         // gutter (BD)
                boolean autoHeight = input.readBit();
                input.readBit();           // flow reversed (B)
                if (!autoHeight && columnType == 2) {
                    for (int i = 0; i < heightCount; i++) {
                        r.readBitDouble(); // column height (BD)
                    }
                }
            }
        }

        // annotative data (§20.4.4)
        int annotativeSize = r.readBitShort();
        if (annotativeSize > 0) {
            for (int i = 0; i < annotativeSize; i++) {
                input.readBits(8);
            }
            r.readBitShort();              // unknown (BS)
        }
        return annotativeSize > 0;
    }

    // --- private helpers ---

    private static long readRawLong(BitInput input) {
        long b0 = input.readBits(8) & 0xFF;
        long b1 = input.readBits(8) & 0xFF;
        long b2 = input.readBits(8) & 0xFF;
        long b3 = input.readBits(8) & 0xFF;
        return b0 | (b1 << 8) | (b2 << 16) | (b3 << 24);
    }
}
