# Stage-by-stage DWG parsing test

## Overview

`DwgParsingStageTest` splits parsing a DWG file into six stages and reports the success or failure of each one.

It prints exactly which step failed, which makes problems easy to locate.

> **Note:** the tool's console messages are currently printed in Korean. The example output below is translated.

---

## Stages

### STAGE 1: Reading the file
- Reads the sample DWG file into a byte array
- Checks the file size

### STAGE 2: Detecting the version
- Extracts the DWG version string from the file header (first 6 bytes)
- Checks that the version is supported
- Example: `AC1021` → R2007

### STAGE 3: Parsing the header
- Decodes the file header (0x80 bytes)
- Extracts the meta information:
  - maintenance version
  - code page
  - security flags (encrypted or not)
  - section offsets

### STAGE 4: Extracting the sections
- Parses the section map with the file structure handler (R2004, R2007 and so on)
- Extracts each section's position and size
- Includes LZ77 decompression for R2007+
- Extracted sections:
  - `AcDb:Header` - header variables
  - `AcDb:Classes` - class definitions
  - `AcDb:Handles` - handle map
  - `AcDb:AcDbObjects` - all objects

### STAGE 5: Parsing individual sections
Each section is turned into domain objects by its section parser:

#### [5-1] Header section
- Creates the `HeaderVariables` object
- Loads 500+ header variables
- Samples: DIMSCALE, LTSCALE, LUNITS and so on

#### [5-2] Classes section
- Creates the list of custom class definitions
- Checks the class count
- Shows class names and numbers

#### [5-3] Handles section
- Creates the `HandleRegistry` (handle → file offset map)
- Checks the total handle count

### STAGE 6: Parsing the whole document (high-level API)
- Calls `DwgReader.open()`, which performs all the stages above
- Returns the final `DwgDocument`
- Statistics:
  - total object count
  - layer count and list
  - entity count and type distribution

---

## Usage

### 1. Prepare a sample DWG file
Prepare a real AutoCAD DWG file.

#### Creating one in AutoCAD:
1. Start AutoCAD
2. Create a new drawing
3. Add a few shapes (e.g. Line, Circle, Layer)
4. Save it (version: R2004, R2007, R2013 and so on)

#### Suggested samples per version:
- **R2004 (.dwg)**: the most compatible
- **R2007 (.dwg)**: tests LZ77 compression
- **R13/R14 (.dwg)**: the oldest supported versions

### 2. Run the test

#### Windows:
```bash
run_test.bat path\to\sample.dwg
```

#### macOS/Linux:
```bash
./run_test.sh path/to/sample.dwg
```

#### Running Java directly:
```bash
mvn compile
java -cp target/classes io.dwg.test.DwgParsingStageTest path/to/sample.dwg
```

### 3. Reading the output

#### Success:
```
═══════════════════════════════════════════════════════════════
  DWG parsing test, stage by stage
═══════════════════════════════════════════════════════════════
File: sample.dwg

[✓] STAGE 1: file read (123456 bytes)

─────────────────────────────────────────────────────────────
STAGE 2: Detecting the version
─────────────────────────────────────────────────────────────
  ✓ Detected version: R2007 (AC1021)

─────────────────────────────────────────────────────────────
STAGE 3: Parsing the header
─────────────────────────────────────────────────────────────
  ✓ Header parsed
    - Version: R2007
    - Maintenance version: 0
    - Code page: 20127
    - Security flags: 0x00000000 (not encrypted)

[... continued ...]

═══════════════════════════════════════════════════════════════
  [✓] All stages parsed
═══════════════════════════════════════════════════════════════
```

#### Failure:
```
─────────────────────────────────────────────────────────────
STAGE 5: Parsing individual sections
─────────────────────────────────────────────────────────────
  [5-1] Header section
    ✓ Parsed
      - DIMSCALE: 1.00
      - LTSCALE: 1.00
      - LUNITS: 2
  [5-2] Classes section
    ✗ Failed: IndexOutOfBoundsException
  [5-3] Handles section
    ✓ Parsed
      - Handles: 145

[... continued ...]

═══════════════════════════════════════════════════════════════
  [✗] Parsing failed
═══════════════════════════════════════════════════════════════
Error: IndexOutOfBoundsException
    at io.dwg.sections.classes.ClassesSectionParser.parse(...)
    ...
```

### 4. Analysing a failure

| Failed stage | Likely cause | What to do |
|----------|---------|------|
| **STAGE 2** | Unsupported version | Add the version to `DwgVersion` and implement its handler |
| **STAGE 3** | Header structure differs | Review the per-version header fields |
| **STAGE 4** | Section map parsing error | Recheck the spec; LZ77 compression problems |
| **STAGE 5-1** | Missing header variable field or wrong type | Fix `HeaderSectionParser` |
| **STAGE 5-2** | Class structure parsing error | Review the sentinel or the size calculation |
| **STAGE 5-3** | Handle map format differs | Review the modular encoding or the block size |
| **STAGE 6** | Objects section parsing | Add fields per entity type, implement the ObjectReader |

---

## Extending

### Adding a new entity type:

1. Create a new class in `io.dwg.entities.concrete`:
```java
public class DwgPolyline extends AbstractDwgEntity {
    private List<Point3D> vertices;
    // ...
}
```

2. Register it with `ObjectTypeResolver`:
```java
resolver.register(new PolylineObjectReader());
```

3. Implement the `ObjectReader`:
```java
public class PolylineObjectReader implements ObjectReader {
    @Override
    public void read(DwgObject target, BitStreamReader r, DwgVersion v) {
        // parsing logic
    }
}
```

4. Run the test again and check the entity count

---

## Checklist

- [ ] Sample DWG file prepared (R2004 or later)
- [ ] STAGES 1-3 pass (file read, version detected, header parsed)
- [ ] STAGE 4 passes (sections extracted)
- [ ] STAGE 5 individual sections parsed
- [ ] STAGE 6 DwgDocument created and objects can be queried
- [ ] Field parsing verified per entity

---

## Debugging tips

### 1. Add logging to a stage:
```java
// add this to the test code
BitStreamReader r = reader(stream, version);
System.out.printf("  [DEBUG] Position before: %d bits\n", r.position());
HeaderVariables vars = parse(stream, version);
System.out.printf("  [DEBUG] Position after: %d bits\n", r.position());
```

### 2. Look at a hex dump:
```java
byte[] data = stream.rawBytes();
for (int i = 0; i < Math.min(256, data.length); i++) {
    System.out.printf("%02X ", data[i]);
    if ((i + 1) % 16 == 0) System.out.println();
}
```

### 3. Test one section only:
```java
// parse only the handles section
HandleRegistry registry = new HandlesSectionParser()
    .parse(sections.get("AcDb:Handles"), version);
```

---

## References

- OpenDesign Specification v5.4.1 (public specification)
- The DWG file format: https://en.wikipedia.org/wiki/Autodesk_DWG
