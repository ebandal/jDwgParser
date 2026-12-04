package io.dwg.sections.objects;

import java.nio.charset.Charset;
import java.util.Map;

/**
 * What writing one object needs besides the object: the document's application names (the EED
 * refers to applications by their APPID handle) and the drawing's code page, and the places in
 * the data that are filled in once what follows them is written.
 */
public final class ObjectWriteContext {

    /** APPID handle of each application name, for the EED. */
    final Map<String, Long> applications;
    /** The drawing's code page number (the header's DWGCODEPAGE), stored with EED strings. */
    final int codePage;
    final Charset charset;

    /** Bit position of the RL object size in bits (R2000–R2007), -1 when there is none. */
    long bitSizeAt = -1;
    /** Whether the common entity data was written (the handle stream then has the entity handles). */
    boolean entity;
    /** R13-R2000: the Nolinks flag written; without it the previous and next entity follow the handles. */
    boolean noLinks;

    /** Handles a type's data refers to, in the order its handle stream holds them (see {@link #handleSlots()}). */
    private final java.util.List<Long> handleSlots = new java.util.ArrayList<>();

    /**
     * The handles collected while the data of the object is written, for types whose handle
     * stream holds the handles of their data in the order the data mentions them (the
     * counterpart of {@code ObjectHeaderData.handleSlots}). Cleared for each object.
     */
    public java.util.List<Long> handleSlots() { return handleSlots; }

    /** Codes of handle slots other than 5 (hard pointer), by their index in {@link #handleSlots()}. */
    private final java.util.Map<Integer, Integer> handleSlotCodes = new java.util.HashMap<>();

    public java.util.Map<Integer, Integer> handleSlotCodes() { return handleSlotCodes; }

    /** Empties the handle slots for the next object. */
    public void clearHandleSlots() {
        handleSlots.clear();
        handleSlotCodes.clear();
    }

    /** Objects that are not written (decision (a) of the design); references to them are left out. */
    private java.util.Set<Long> leftOut = java.util.Collections.emptySet();

    /**
     * The handles of the objects that are not written. The common data leaves references to them
     * out (reactors; the extension dictionary becomes null), and so do dictionaries (their
     * entries) and block headers (their entities).
     */
    public void setLeftOut(java.util.Set<Long> handles) { this.leftOut = handles; }

    private final java.util.Map<Long, java.util.List<Long>> nulled = new java.util.TreeMap<>();

    /** By object, the references in its data to objects that are not written, written as null. */
    public java.util.Map<Long, java.util.List<Long>> nulledReferences() { return nulled; }

    void noteNulled(long object, java.util.List<Long> handles) {
        if (!handles.isEmpty()) {
            nulled.put(object, new java.util.ArrayList<>(handles));
        } else {
            nulled.remove(object);
        }
    }

    /** Whether the object {@code handle} is not written. */
    public boolean isLeftOut(long handle) { return leftOut.contains(handle); }

    /** {@code handles} without those of objects that are not written. */
    public java.util.List<io.dwg.core.type.DwgHandleRef> written(java.util.List<io.dwg.core.type.DwgHandleRef> handles) {
        if (leftOut.isEmpty()) {
            return handles;
        }
        java.util.List<io.dwg.core.type.DwgHandleRef> out = new java.util.ArrayList<>();
        for (io.dwg.core.type.DwgHandleRef h : handles) {
            if (h == null || !leftOut.contains(h.rawHandle())) {
                out.add(h);
            }
        }
        return out;
    }

    /** The BYBLOCK and CONTINUOUS linetypes (R13/R14 refer to them by handle; R2000+ have flags). */
    private long byBlockLinetype;
    private long continuousLinetype;

    public void setLinetypes(long byBlock, long continuous) {
        this.byBlockLinetype = byBlock;
        this.continuousLinetype = continuous;
    }

    /** The R13/R14 linetype handle of the entity written last (0: by layer). */
    long r13LinetypeHandle;

    /**
     * The R13/R14 linetype handle for the R2000 linetype flags {@code flags} (0 by layer, 1 by
     * block, 2 continuous, 3 the handle {@code handle}); 0 for by layer.
     */
    long r13Linetype(int flags, long handle) {
        switch (flags) {
            case 1: return byBlockLinetype;
            case 2: return continuousLinetype;
            case 3: return handle;
            default: return 0;
        }
    }

    private final java.util.Map<String, Integer> lost = new java.util.TreeMap<>();

    /** What the version written cannot hold, with how many objects had it. */
    public java.util.Map<String, Integer> lost() { return lost; }

    public void lose(String what) { lost.merge(what, 1, Integer::sum); }

    private java.util.Map<Long, String> blockNames = java.util.Collections.emptyMap();
    private java.util.Map<String, Long> blockHandles = java.util.Collections.emptyMap();

    /**
     * The block records of the drawing, by handle and by name (upper case): R13/R14 give
     * DIMBLK, DIMBLK1, DIMBLK2 as names, R2000+ as handles.
     */
    public void setBlocks(java.util.Map<Long, String> names, java.util.Map<String, Long> handles) {
        this.blockNames = names;
        this.blockHandles = handles;
    }

    /** The name of block record {@code handle}; "" for none. */
    public String blockName(long handle) {
        String name = blockNames.get(handle);
        return name == null ? "" : name;
    }

    /** The handle of the block record named {@code name}; 0 for none. */
    public long blockHandle(String name) {
        Long h = name == null ? null : blockHandles.get(name.toUpperCase(java.util.Locale.ROOT));
        return h == null ? 0 : h;
    }

    /** The extended data of the object being written, when its type gives other data than its own; null otherwise. */
    java.util.List<io.dwg.entities.XDataRecord> extendedData;

    /** The handle of the APPID named {@code name}, or null. */
    public Long applicationHandle(String name) {
        return applications.get(name);
    }

    private int sourceMaintenance;

    /** The maintenance version of the file the objects were read from (the drawing format of proxies). */
    public int sourceMaintenance() { return sourceMaintenance; }
    public void setSourceMaintenance(int maintenance) { this.sourceMaintenance = maintenance; }

    private int targetMaintenance = -1;

    private Map<Long, io.dwg.entities.DwgObject> objects = java.util.Collections.emptyMap();

    /** The objects of the drawing being written, by handle (for objects whose data is in others). */
    public void setObjects(Map<Long, io.dwg.entities.DwgObject> objects) { this.objects = objects; }

    /** The object of the drawing with handle {@code handle}, or null. */
    public io.dwg.entities.DwgObject object(long handle) { return objects.get(handle); }

    private final Map<Long, Long> extensionDictionaries = new java.util.HashMap<>();

    /** Gives the object {@code handle} the extension dictionary {@code dictionary} in the file written (one made for it). */
    public void setExtensionDictionary(long handle, long dictionary) { extensionDictionaries.put(handle, dictionary); }

    /** The extension dictionary of {@code o} in the file written. */
    public java.util.Optional<io.dwg.core.type.DwgHandleRef> extensionDictionary(io.dwg.entities.DwgObject o) {
        Long d = extensionDictionaries.get(o.handle());
        return d != null ? java.util.Optional.of(io.dwg.core.type.DwgHandleRef.of(d)) : o.xDicHandle();
    }

    /**
     * The handle of entry {@code name} of the dictionary {@code dictionary} of the named objects
     * dictionary (the dictionary without an owner), 0 when the drawing has none.
     */
    public long namedObject(String dictionary, String name) {
        for (io.dwg.entities.DwgObject o : objects.values()) {
            if (o instanceof io.dwg.entities.concrete.DwgDictionary
                    && (o.ownerHandle() == null || o.ownerHandle().isNull())) {
                io.dwg.core.type.DwgHandleRef d = ((io.dwg.entities.concrete.DwgDictionary) o).getEntry(dictionary);
                io.dwg.entities.DwgObject sub = d == null ? null : objects.get(d.rawHandle());
                if (sub instanceof io.dwg.entities.concrete.DwgDictionary) {
                    io.dwg.core.type.DwgHandleRef e = ((io.dwg.entities.concrete.DwgDictionary) sub).getEntry(name);
                    if (e != null) {
                        return e.rawHandle();
                    }
                }
            }
        }
        return 0;
    }

    /** The maintenance version in the header of the file being written; -1 when not known. */
    public int targetMaintenance() { return targetMaintenance; }
    public void setTargetMaintenance(int maintenance) { this.targetMaintenance = maintenance; }

    /**
     * The padding bits after the handle stream of an object written without a record (spec §20.1
     * does not say what they are). Samples settled it, per file: the AutoCAD files of R14–R2013
     * and the R2018 files of maintenance version 0 pad with ones (all 112 files), the R13 file and
     * the R2018 files of maintenance version 4 with zeros (all 18). The files of other programs
     * mix them. Other R2018 maintenance versions: not yet checked against a file (taken as ones).
     */
    /**
     * Whether owners are written as their handles (code 4) without a record: in the R2018 files of
     * maintenance version 4 all 1,888 owners of the samples are, in the others mostly offsets
     * ({@link io.dwg.core.io.BitWriter#writeOwnerReference}).
     */
    boolean absoluteOwners(io.dwg.core.version.DwgVersion v) {
        return v.from(io.dwg.core.version.DwgVersion.R2018) && targetMaintenance == 4;
    }

    int padding(io.dwg.core.version.DwgVersion v, int bits) {
        boolean zeros = v == io.dwg.core.version.DwgVersion.R13
                || v.from(io.dwg.core.version.DwgVersion.R2018) && targetMaintenance == 4;
        return zeros ? 0 : (1 << bits) - 1;
    }

    /** R2010+: whether the entity being written has its AcDbColor in the handle stream. */
    boolean colorHandleInStream;

    /** R2010+: the size in bits of the handle stream of the object just written (§20.1). */
    long handleStreamBits = -1;


    /** The version the objects were read from, or null when not known (taken to be the one written). */
    private io.dwg.core.version.DwgVersion sourceVersion;

    /**
     * The version the objects were read from. Objects kept as the bytes of that version (types
     * this library does not read) are written only into the same version.
     */
    public void setSourceVersion(io.dwg.core.version.DwgVersion v) { this.sourceVersion = v; }

    public io.dwg.core.version.DwgVersion sourceVersion() { return sourceVersion; }

    /** Whether the objects come from R2007+ (no 64-flag of table records) and go before R2007. */
    boolean referencedNotHeld(io.dwg.core.version.DwgVersion v) {
        return sourceVersion != null && sourceVersion.from(io.dwg.core.version.DwgVersion.R2007)
                && !v.from(io.dwg.core.version.DwgVersion.R2007);
    }

    /** The charset of the drawing's code page (strings before R2007). */
    public Charset charset() { return charset; }

    /** The drawing's code page, as the file header numbers it. */
    public int codePage() { return codePage; }

    /** R13–R2000: previous and next entity by handle ({@link EntityChains#toLinks}), or null. */
    private Map<Long, long[]> links;

    /**
     * The links of the entities, from the ordered lists of the model. Without them the links are
     * written as the record has them (or Nolinks without a record), which only writes the same
     * order again.
     */
    public void setLinks(Map<Long, long[]> links) { this.links = links; }

    /** The previous and next entity of {@code handle} ({0, 0} when it is in no list), or null without links. */
    long[] links(long handle) {
        if (links == null) {
            return null;
        }
        long[] l = links.get(handle);
        return l == null ? new long[] {0, 0} : l;
    }

    public ObjectWriteContext(Map<String, Long> applications, int codePage, Charset charset) {
        this.applications = applications;
        this.codePage = codePage;
        this.charset = charset;
    }
}
