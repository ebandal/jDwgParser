package io.dwg.format.r2000;

import io.dwg.core.io.BitInput;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.AbstractFileStructureHandler;
import io.dwg.format.common.FileHeaderFields;
import io.dwg.format.common.SectionType;
import io.dwg.format.r13.R13FileHeaderReader;
import io.dwg.format.r13.R13SectionLocator;
import java.util.HashMap;
import java.util.Map;

/**
 * R2000 DWG FILE FORMAT ORGANIZATION (스펙 §3 변형)
 * R13/R14와 유사한 구조이지만 몇 가지 확장 포함
 */
public class R2000FileStructureHandler extends AbstractFileStructureHandler {

    @Override
    public DwgVersion version() {
        return DwgVersion.R2000;
    }

    @Override
    public boolean supports(DwgVersion version) {
        return version == DwgVersion.R2000;
    }

    @Override
    public FileHeaderFields readHeader(BitInput input) throws Exception {
        R13FileHeaderReader.Header h = R13FileHeaderReader.read(input, "AC1015"::equals, "R2000");

        FileHeaderFields fields = new FileHeaderFields(DwgVersion.R2000);
        fields.setPreviewOffset(h.imageSeeker);
        fields.setMaintenanceVersion(h.maintenanceVersion);
        fields.setCodePage(h.codePage);

        // Records 0-2 locate the header variables, the classes and the object map. The
        // objects themselves are found through the object map, so record 3 is not used here.
        String[] names = {
            SectionType.HEADER.sectionName(),
            SectionType.CLASSES.sectionName(),
            SectionType.HANDLES.sectionName()
        };
        Map<String, Long> offsets = new HashMap<>();
        Map<String, Long> sizes = new HashMap<>();
        for (R13SectionLocator locator : h.locators) {
            int number = locator.recordNumber();
            if (number < names.length) {
                offsets.put(names[number], locator.seeker());
                sizes.put(names[number], locator.size());
            }
        }
        fields.setSectionOffsets(offsets);
        fields.setSectionSizes(sizes);
        fields.setSectionLocators(h.locators);
        return fields;
    }

    @Override
    public Map<String, SectionInputStream> readSections(BitInput input, FileHeaderFields header) throws Exception {
        Map<String, SectionInputStream> sections = new HashMap<>();
        Map<String, Long> offsets = header.sectionOffsets();
        Map<String, Long> sizes = header.sectionSizes();

        for (String sectionName : offsets.keySet()) {
            long offset = offsets.get(sectionName);
            long size = sizes.get(sectionName);

            if (size <= 0 || offset < 0) {
                continue;
            }

            try {
                input.seek(offset * 8); // Convert byte offset to bit offset
                // a section that does not fit in the file is left out (the file is damaged)
                if (input instanceof ByteBufferBitInput && size * 8 > ((ByteBufferBitInput) input).bitsLeft()) {
                    continue;
                }
                byte[] sectionData = new byte[(int) size];
                for (int i = 0; i < size; i++) {
                    sectionData[i] = (byte) input.readRawChar();
                }
                sections.put(sectionName, new SectionInputStream(sectionData, sectionName));
            } catch (io.dwg.core.io.ReadLimits.LimitExceededException limit) {
                throw limit;
            } catch (RuntimeException e) {
                // left out, as above
            }
        }

        return sections;
    }

}
