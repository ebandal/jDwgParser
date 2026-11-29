package io.dwg.format.r2007;

import io.dwg.core.io.BitInput;
import io.dwg.core.io.ByteBufferBitInput;
import io.dwg.core.io.SectionInputStream;
import io.dwg.core.util.Lz77Decompressor;
import io.dwg.core.util.ReedSolomonDecoder;
import io.dwg.core.version.DwgVersion;
import io.dwg.format.common.AbstractFileStructureHandler;
import io.dwg.format.common.FileHeaderFields;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.List;

/**
 * 스펙 §5 (R2007 DWG FILE FORMAT ORGANIZATION) 구현.
 * LZ77 압축, UTF-16 문자열, Page Map → Section Map 처리.
 */
public class R2007FileStructureHandler extends AbstractFileStructureHandler {

    @Override
    public DwgVersion version() { return DwgVersion.R2007; }

    @Override
    public boolean supports(DwgVersion version) {
        return version == DwgVersion.R2007 || version == DwgVersion.R2010;
    }

    // -------------------------------------------------------------------------
    // readHeader
    // -------------------------------------------------------------------------
    @Override
    public FileHeaderFields readHeader(BitInput input) throws Exception {
        FileHeaderFields fields = new FileHeaderFields(DwgVersion.R2007);
        R2007FileHeader h = R2007FileHeader.read(input);

        fields.setPageMapOffset(h.pageMapOffset());
        fields.setPageMapSizeComp(h.pageMapSizeComp());
        fields.setPageMapSizeUncomp(h.pageMapSizeUncomp());
        fields.setSectionMapId(h.sectionsMapId());
        fields.setSectionsMapSizeComp(h.sectionsMapSizeComp());
        fields.setSectionsMapSizeUncomp(h.sectionsMapSizeUncomp());

        return fields;
    }

    // -------------------------------------------------------------------------
    // readSections
    // -------------------------------------------------------------------------
    @Override
    public Map<String, SectionInputStream> readSections(BitInput input, FileHeaderFields header)
            throws Exception {
        Map<String, SectionInputStream> sections = new HashMap<>();

        try {
            byte[] fileData = readAllData(input);

            R2007FileHeader r2007Header = R2007FileHeader.read(
                new ByteBufferBitInput(java.nio.ByteBuffer.wrap(fileData)));

            byte[] pageMapDecompressed = R2007SystemPageReader.readSystemPage(
                new ByteBufferBitInput(java.nio.ByteBuffer.wrap(fileData)),
                0x480L + r2007Header.pageMapOffset(), r2007Header.pageMapSizeComp(),
                r2007Header.pageMapSizeUncomp(), r2007Header.pageMapCorrection());

            java.util.List<R2007PageMapParser.PageMapEntry> pageMap =
                R2007PageMapParser.parsePageMap(pageMapDecompressed);

            long cumulativeOffset = 0, sectionMapFileOffset = -1;
            for (R2007PageMapParser.PageMapEntry entry : pageMap) {
                if (entry.pageId == r2007Header.sectionsMapId()) {
                    // the page map lists the pages in file order, starting right after the 0x480 byte header
                    sectionMapFileOffset = 0x480L + cumulativeOffset;
                    break;
                }
                cumulativeOffset += entry.size;
            }

            if (sectionMapFileOffset >= 0) {
                byte[] sectionMapDecompressed = R2007SystemPageReader.readSystemPage(
                    new ByteBufferBitInput(java.nio.ByteBuffer.wrap(fileData)),
                    sectionMapFileOffset, r2007Header.sectionsMapSizeComp(),
                    r2007Header.sectionsMapSizeUncomp(), r2007Header.sectionsMapCorrection());

                java.util.List<R2007SectionMapParser.SectionMapEntry> sectionMap =
                    R2007SectionMapParser.parseSectionMap(sectionMapDecompressed);

                for (int i = 0; i < sectionMap.size(); i++) {
                    R2007SectionMapParser.SectionMapEntry section = sectionMap.get(i);
                    byte[] sectionData;
                    try {
                        sectionData = extractObjectsData(fileData, section, pageMap,
                            r2007Header.pageMapOffset());
                    } catch (io.dwg.core.io.ReadLimits.LimitExceededException limit) {
                        throw limit;
                    } catch (Exception e) {
                        continue;                   // one section that cannot be read does not take the others
                    }

                    if (sectionData != null && sectionData.length > 0) {
                        String sectionName = section.sectionName;
                        sections.put(sectionName, new SectionInputStream(sectionData, sectionName));
                    }
                }
            }
        } catch (io.dwg.core.io.ReadLimits.LimitExceededException limit) {
            throw limit;
        } catch (Exception e) {
            // R2007 parsing failure is non-fatal — return empty sections
        }

        return sections;
    }

    /** Section encoding whose Reed-Solomon code words are not interleaved (§5.13.1). */
    private static final long NOT_INTERLEAVED = 1;

    /**
     * Extract Objects section data using RS(255,251) + LZ77 decompression
     */
    private byte[] extractObjectsData(byte[] fileData,
            R2007SectionMapParser.SectionMapEntry objectsSection,
            java.util.List<R2007PageMapParser.PageMapEntry> pageMap,
            long pageMapOffset) throws Exception {

        io.dwg.core.io.ReadLimits.reserve((long) (objectsSection.dataSize), "R2007FileStructureHandler");
        byte[] allObjectsData = new byte[(int)objectsSection.dataSize];

        for (int p = 0; p < objectsSection.pages.size(); p++) {
            R2007SectionMapParser.SectionPageEntry page = objectsSection.pages.get(p);

            long filePageOffset = -1, pageSize = -1, cumul = 0;
            for (R2007PageMapParser.PageMapEntry pm : pageMap) {
                if (pm.pageId == page.id) {
                    filePageOffset = 0x480L + cumul;
                    pageSize = pm.size;
                    break;
                }
                cumul += pm.size;
            }

            if (filePageOffset < 0) continue;

            io.dwg.core.io.ReadLimits.reserve((long) (pageSize), "R2007FileStructureHandler");
            byte[] rsData = new byte[(int)pageSize];
            System.arraycopy(fileData, (int)filePageOffset, rsData, 0, (int)pageSize);

            // §5.4, §5.13: the page data is padded to a multiple of 8 bytes and Reed-Solomon
            // encoded in code words of 251 data bytes. Sections of encoding 4 interleave the code
            // words; those of encoding 1 (AppInfo, Preview, ...) do not: their data blocks come
            // one after another, then the parity. Found on the samples: read interleaved, an
            // encoding 1 page of more than one block is scrambled (the preview's start sentinel
            // of §14 is only there when it is read in order).
            long alignedSize = (page.compSize + 7) & ~7L;
            int blockCount = (int) ((alignedSize + ReedSolomonDecoder.DATA_PAGE_DATA_SIZE - 1)
                / ReedSolomonDecoder.DATA_PAGE_DATA_SIZE);
            byte[] pedata = objectsSection.encoded == NOT_INTERLEAVED
                ? java.util.Arrays.copyOf(rsData, blockCount * ReedSolomonDecoder.DATA_PAGE_DATA_SIZE)
                : ReedSolomonDecoder.deinterleave(rsData, blockCount, ReedSolomonDecoder.DATA_PAGE_DATA_SIZE);

            byte[] decompressed;
            if (page.compSize < page.uncompSize) {
                // the compressed data is compSize bytes; the rest of the blocks is filler
                Lz77Decompressor lz77 = new Lz77Decompressor();
                decompressed = lz77.decompress(java.util.Arrays.copyOf(pedata, (int) page.compSize),
                    (int) page.uncompSize);
            } else {
                decompressed = pedata;
            }

            // §5.5: each page holds the section data from its offset, uncompSize bytes long. A page
            // that is stored uncompressed comes out of the Reed-Solomon blocks padded to whole
            // blocks, and pages that are not in the file (all zeros, §5.2) leave a gap of zeros.
            long at = page.offset;
            int length = (int) Math.min(page.uncompSize, decompressed.length);
            if (at >= 0 && at + length <= allObjectsData.length) {
                System.arraycopy(decompressed, 0, allObjectsData, (int) at, length);
            }
        }

        return allObjectsData;
    }

    private byte[] readAllData(BitInput input) throws Exception {
        // the reader gives the whole file from its start: use it, not a copy of it
        if (input instanceof ByteBufferBitInput && input.position() == 0
                && ((ByteBufferBitInput) input).backingArray() != null) {
            return ((ByteBufferBitInput) input).backingArray();
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        while (!input.isEof()) {
            baos.write(input.readRawChar());
        }
        return baos.toByteArray();
    }

    // -------------------------------------------------------------------------
    // writeHeader / writeSections (Phase 3)
    // -------------------------------------------------------------------------

}
