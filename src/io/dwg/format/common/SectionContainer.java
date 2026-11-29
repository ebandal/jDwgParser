package io.dwg.format.common;

import java.util.Map;

/**
 * The container of an R2004–R2018 file as it was read (spec chapters 4 and 5): sections by name,
 * written back into the same arrangement. Not part of the API yet.
 */
public interface SectionContainer {

    /** The data of section {@code name} as the file had it, or null. */
    byte[] sectionData(String name);

    /** The file with {@code data} (section name → its data); other sections as they were. */
    byte[] write(Map<String, byte[]> data) throws Exception;

    /** The time in the object free space minus TDUPDATE, in milliseconds, as the file had them. */
    long freeSpaceTimeOffset();

    void setFreeSpaceTimeOffset(long ms);
}
