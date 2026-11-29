package io.dwg.format.r13;

import io.dwg.core.io.BitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.AbstractFileStructureHandler;
import io.dwg.format.common.FileHeaderFields;
import java.util.HashMap;
import java.util.Map;

/**
 * 스펙 §3 (R13-R15 DWG FILE FORMAT ORGANIZATION) 구현
 */
public class R13FileStructureHandler extends AbstractFileStructureHandler {

    @Override
    public DwgVersion version() {
        return DwgVersion.R13;
    }

    @Override
    public boolean supports(DwgVersion version) {
        return version == DwgVersion.R13 || version == DwgVersion.R14;
    }

    @Override
    public FileHeaderFields readHeader(BitInput input) throws Exception {
        R13FileHeaderReader.Header h = R13FileHeaderReader.read(input, id -> id.startsWith("AC101"), "R13");

        FileHeaderFields fields = new FileHeaderFields(DwgVersion.R13);
        fields.setPreviewOffset(h.imageSeeker);
        fields.setMaintenanceVersion(h.maintenanceVersion);
        fields.setCodePage(h.codePage);

        Map<String, Long> offsets = new HashMap<>();
        Map<String, Long> sizes = new HashMap<>();
        for (R13SectionLocator locator : h.locators) {
            offsets.put(locator.toSectionName(), locator.seeker());
            sizes.put(locator.toSectionName(), locator.size());
        }
        fields.setSectionOffsets(offsets);
        fields.setSectionSizes(sizes);
        fields.setSectionLocators(h.locators);
        return fields;
    }

    @Override
    public Map<String, SectionInputStream> readSections(BitInput input, FileHeaderFields header) throws Exception {
        Map<String, SectionInputStream> sections = new HashMap<>();

        if (header.sectionOffsets() == null || header.sectionOffsets().isEmpty()) {
            return sections;
        }

        if (header.sectionSizes() == null) {
            return sections;
        }

        for (String sectionName : header.sectionOffsets().keySet()) {
            try {
                long offset = header.sectionOffsets().get(sectionName);
                long size = header.sectionSizes().get(sectionName);

                if (offset == 0 || size == 0) {
                    continue;
                }

                input.seek(offset * 8);
                if (input instanceof io.dwg.core.io.ByteBufferBitInput
                        && size * 8 > ((io.dwg.core.io.ByteBufferBitInput) input).bitsLeft()) {
                    continue;                       // does not fit in the file
                }

                // Read full section bytes — Header/Classes parsers read their own sentinels
                byte[] sectionData = new byte[(int) size];
                for (int i = 0; i < size; i++) sectionData[i] = (byte) input.readRawChar();

                sections.put(sectionName, new SectionInputStream(sectionData, sectionName));

            } catch (io.dwg.core.io.ReadLimits.LimitExceededException limit) {
                throw limit;
            } catch (Exception e) {
                // Skip sections that fail to read
            }
        }

        return sections;
    }

}
