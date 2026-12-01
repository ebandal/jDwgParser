package io.dwg.entities.concrete;

import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObject;
import io.dwg.entities.DwgObjectType;

/**
 * An entity of a class this library does not read (spec §20.4: the classes of the Classes section
 * marked as entities, such as ARC_DIMENSION or the entities of other applications; the subclasses
 * {@link DwgSurface}, {@link DwgMesh} and {@link DwgUnderlay} are classes not described by the
 * specification). Its common
 * entity data (layer, color, proxy graphics, owner ...) is read into the model like that of any
 * entity; its own data is kept as the bytes of the object ({@link #rawData()}), with where its
 * parts are in them, so that it can be written into another version as a proxy entity.
 */
public class DwgGenericEntity extends AbstractDwgEntity {
    private final DwgObjectType type;
    private String className;
    private long ownDataFrom = -1;
    private long ownHandlesFrom = -1;
    private long handleStreamFrom = -1;
    private long stringsFrom = -1;
    private long stringsTo = -1;

    public DwgGenericEntity(DwgObjectType type) {
        this.type = type;
    }

    @Override
    public DwgObjectType objectType() { return type; }

    /** The DXF name of the class (for example "ARC_DIMENSION"), or null when not known. */
    public String className() { return className; }
    public void setClassName(String className) { this.className = className; }

    /** Where the entity's own data starts in {@link #rawData()}, in bits (after the common entity data); -1 when not known. */
    public long ownDataFrom() { return ownDataFrom; }
    /** Where the entity's own handles start in {@link #rawData()}, in bits (after the common handles); -1 when not known. */
    public long ownHandlesFrom() { return ownHandlesFrom; }
    /** Where the handle stream starts in {@link #rawData()}, in bits; -1 when not known. */
    public long handleStreamFrom() { return handleStreamFrom; }
    /** R2007+: where the string stream starts in {@link #rawData()}, in bits; -1 when there is none. */
    public long stringsFrom() { return stringsFrom; }
    /** R2007+: where the string stream ends (its size follows), in bits; -1 when there is none. */
    public long stringsTo() { return stringsTo; }

    public void setOwnDataFrom(long bit) { this.ownDataFrom = bit; }
    public void setOwnHandlesFrom(long bit) { this.ownHandlesFrom = bit; }
    public void setHandleStreamFrom(long bit) { this.handleStreamFrom = bit; }
    public void setStrings(long from, long to) { this.stringsFrom = from; this.stringsTo = to; }

    /** The class name of an object of a class this library does not read, or null. */
    public static String classNameOf(DwgObject o) {
        if (o instanceof DwgGenericEntity) {
            return ((DwgGenericEntity) o).className();
        }
        return o instanceof DwgGenericObject ? ((DwgGenericObject) o).className() : null;
    }
}
