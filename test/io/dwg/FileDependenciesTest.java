package io.dwg;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.jupiter.api.Test;

import io.dwg.api.DwgFileWriter;
import io.dwg.api.DwgReader;
import io.dwg.core.version.DwgVersion;
import io.dwg.sections.appdata.FileDependencies;

/**
 * AcDb:FileDepList (spec chapter 17) is carried into other versions: the R2004 Arc.dwg saved as
 * R2007 and R2010 has the list of AutoCAD's own copies byte for byte (strings as UTF-16), and the
 * R2007 one saved as R2004 that of the R2004 copy (8-bit strings). The R2007 section is written
 * with encryption 2 and its data stored as it is.
 */
class FileDependenciesTest {

    @Test
    void theListIsCarriedIntoOtherVersions() throws Exception {
        Samples.assumePresent();
        assertCarried("2004", "2007", DwgVersion.R2007);
        assertCarried("2004", "2010", DwgVersion.R2010);
        assertCarried("2007", "2004", DwgVersion.R2004);
    }

    private static void assertCarried(String from, String to, DwgVersion v) throws Exception {
        byte[] source = Files.readAllBytes(new File(Samples.DIR, from + "/Arc.dwg").toPath());
        byte[] written = new DwgFileWriter(v).write(DwgReader.defaultReader().open(source));
        byte[] autocad = Files.readAllBytes(new File(Samples.DIR, to + "/Arc.dwg").toPath());
        byte[] ours = DwgReader.defaultReader().open(written).fileDependencies();
        byte[] theirs = DwgReader.defaultReader().open(autocad).fileDependencies();
        assertNotNull(ours, from + " -> " + to);
        assertArrayEquals(FileDependencies.convert(theirs, v.usesUnicode(), v.usesUnicode(), StandardCharsets.ISO_8859_1),
                FileDependencies.convert(ours, v.usesUnicode(), v.usesUnicode(), StandardCharsets.ISO_8859_1), from + " -> " + to);
    }

    @Test
    void stringsChangeFormAndBack() {
        // 1 feature "Acad:Text", 1 file: "a.ttf", "C:\", "", "", index 0, time, size, affects, count
        byte[] r2004 = {
            1, 0, 0, 0, 9, 0, 0, 0, 'A', 'c', 'a', 'd', ':', 'T', 'e', 'x', 't',
            1, 0, 0, 0, 5, 0, 0, 0, 'a', '.', 't', 't', 'f', 3, 0, 0, 0, 'C', ':', '\\', 0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 8, 1, 0, 2, 0, 0, 0,
        };
        byte[] unicode = FileDependencies.convert(r2004, false, true, StandardCharsets.ISO_8859_1);
        assertNotNull(unicode);
        assertArrayEquals(r2004, FileDependencies.convert(unicode, true, false, StandardCharsets.ISO_8859_1));
        byte[] padded = java.util.Arrays.copyOf(r2004, r2004.length + 10);         // the rest of a page
        assertArrayEquals(r2004, FileDependencies.convert(padded, false, false, StandardCharsets.ISO_8859_1));
        assertNull(FileDependencies.convert(java.util.Arrays.copyOf(r2004, 20), false, true, StandardCharsets.ISO_8859_1));
    }
}
