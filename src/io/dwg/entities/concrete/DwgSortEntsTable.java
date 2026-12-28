package io.dwg.entities.concrete;

import java.util.Arrays;

import io.dwg.entities.DwgObjectType;

/**
 * SORTENTSTABLE (a class, spec §20.4.93): the draw order of entities of one block. An entity is
 * drawn at the place of its sort handle; one that is not in the table, at that of its own handle.
 * The object also keeps its bytes, from which it is saved.
 */
public class DwgSortEntsTable extends DwgGenericObject {
    private long block;
    private long[] entities = new long[0];
    private long[] sortHandles = new long[0];

    public DwgSortEntsTable() {
        super(DwgObjectType.UNKNOWN);
    }

    /** The BLOCK_HEADER whose entities these are, 0 when the handles could not be read. */
    public long block() { return block; }

    public int size() { return Math.min(entities.length, sortHandles.length); }

    public long entity(int i) { return entities[i]; }

    /** Where {@link #entity} {@code i} is drawn: a value to compare with handles, not always an object. */
    public long sortHandle(int i) { return sortHandles[i]; }

    public void setBlock(long block) { this.block = block; }
    public void setEntities(long[] handles) { this.entities = Arrays.copyOf(handles, handles.length); }
    public void setSortHandles(long[] handles) { this.sortHandles = Arrays.copyOf(handles, handles.length); }
    /** The number of sort handles read from the data. */
    public int sortHandleCount() { return sortHandles.length; }
}
