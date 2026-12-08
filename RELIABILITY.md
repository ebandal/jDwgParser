# Reliability measurements

How many real drawings jDwgParser reads, how it behaves on damaged files, and how fast it is. Every figure can be reproduced with the steps in "How to reproduce" below.

Measured on 2026-11-26. Environment: Windows 11, OpenJDK 21.

## 1. Reading sample drawings

233 real drawings from R13 to R2018 were read. They come from public examples, issue reproduction files and free drawing sites, and include copies of the same drawing saved in several versions.

| Version | Files | Opened | Objects | Objects with problems | Section problems | MB | Read time (s) | MB/s |
|---|---|---|---|---|---|---|---|---|
| R13 (AC1012) | 1 | 1 | 5,785 | 0 | 1 | 0.5 | 0.01 | 48 |
| R14 (AC1014) | 4 | 4 | 1,550 | 0 | 0 | 0.8 | 0.01 | 58 |
| R2000 (AC1015) | 34 | 34 | 54,016 | 0 | 1 | 15.1 | 0.26 | 59 |
| R2004 (AC1018) | 29 | 29 | 163,136 | 0 | 0 | 10.2 | 0.36 | 29 |
| R2007 (AC1021) | 98 | 98 | 1,611,090 | 0 | 0 | 79.7 | 3.71 | 22 |
| R2010 (AC1024) | 19 | 19 | 4,294 | 0 | 0 | 2.1 | 0.07 | 29 |
| R2013 (AC1027) | 27 | 27 | 353,156 | 0 | 0 | 17.7 | 0.65 | 27 |
| R2018 (AC1032) | 21 | 21 | 51,390 | 0 | 0 | 2.9 | 0.10 | 28 |
| **Total** | **233** | **233** | **2,244,417** | **0** | **2** | 129.0 | 5.18 | 25 |

- **Opened:** files for which a document was returned without an exception.
- **Objects with problems:** objects for which the reader reported a `ReadIssue`. The checks are:
  - the data stream ends exactly at the end of the object's data
  - in R2007+, the string stream is read to its end
  - the handle stream ends within 8 bits of the end of the object
  - all of these are checked for every object (`DwgDocument.issues()`).
- **2 section problems:** two files with bits left after the header variables: 12 bits in `example_r13.dwg` and 1 byte in `2000/PolyLine2D.dwg`. The values read correctly.
- **R12 and earlier:** the 11 files of R12 and earlier (AC1.40 to AC1009) in the same sample folder are outside the supported range and are not opened. `DwgReadException` ("not a DWG file of a supported version") is thrown.
- **Read time:** the second read of each file, after reading it once.

## 2. Damaged files (fuzzing)

Samples were mutated at random and read. Mutations: bit flips, byte changes, overwritten ranges, filling with 0 or 0xFF, and truncation. Each read has a 10-second time limit.

| Run | Input | Opened normally | `DwgReadException` | Other exceptions | Timeouts | Out of memory |
|---|---|---|---|---|---|---|
| Seed 1, 3,000 runs | 127 samples up to 300 KB | 2,730 | 270 | 0 | 0 | 0 |
| Seed 2, 3,000 runs | 231 samples up to 2 MB | 2,855 | 145 | 0 | 0 | 0 |

`DwgReadException` has only three causes: a broken version string, a truncated file header, or a failed R2007 file header check. Any other damage returns a document and is reported as a `ReadIssue`.

When this was first measured, 1,500 runs gave the following failures, all fixed since:
- **7 out-of-memory errors:** broken counts and sizes were trusted and allocated as they were.
- **56 internal exceptions:** `IllegalArgumentException` and `BufferUnderflowException` escaped to the caller.

### What reading promises

- `DwgReader.open` returns a document or throws `DwgReadException` (an `IOException`). No other exception comes out.
- **It throws:** for an unsupported version, when the file header or section structure cannot be read, or when a limit is exceeded.
- **It returns a document:** when one section or object is broken. That part is reported as a `ReadIssue` and the rest is read.
- **Limits:**
  - `maxBytes(long)`: the total bytes that may be allocated for section data in one read. The default is half the JVM's maximum heap.
  - `timeout(Duration)`: no limit by default.

```java
DwgDocument doc = DwgReader.defaultReader()
        .maxBytes(512L << 20)
        .timeout(Duration.ofSeconds(30))
        .open(Paths.get("drawing.dwg"));
```

- **Count and size checks:** counts and sizes read from the file are checked before allocating: inside an object against the bits left in the object, in a section against the limit.

## 3. Speed and memory

The average of one `open(byte[])`, measured with JMH (`-prof gc`).

| File | Size | Time (ms) | Allocated (MB) |
|---|---|---|---|
| example_r14.dwg | 0.44 MB | 6.0 | 3.3 |
| example_2000.dwg | 0.58 MB | 9.7 | 3.9 |
| example_2004.dwg | 0.19 MB | 7.3 | 5.3 |
| example_2007.dwg | 0.46 MB | 9.1 | 7.1 |
| example_2010.dwg | 0.45 MB | 7.8 | 6.5 |
| example_2013.dwg | 0.15 MB | 4.4 | 4.0 |
| example_2018.dwg | 0.15 MB | 4.7 | 4.5 |
| 2018/Dynblocks.dwg | 2.2 MB | 72.1 | 97.9 |

Below is the heap a document holds after reading a large drawing, measured after GC, with the first read time (after one JIT warm-up).

| File | Size | Objects | Read (ms) | Heap (MB) | Heap before reduction (MB) |
|---|---|---|---|---|---|
| Dynblocks.dwg (R2018) | 2.2 MB | 48,101 | 182 | 10 | 27 |
| cold-rolled-steel-production.dwg (R2007) | 5.7 MB | 144,342 | 436 | 37 | 87 |
| ferrari_1.dwg (R2007) | 6.7 MB | 133,464 | 356 | 48 | 95 |
| fish_processing_plant.dwg (R2007) | 14.2 MB | 339,491 | 799 | 91 | 198 |

A document holds about 6 to 7 times the file size (about 270 bytes per object). The first measurement was about 14 times; it was reduced as follows:
- Empty lists created up front for every object are gone. Rare fields (reactors, values, original bytes) are gathered in one object created only when needed.
- Handle references and colors with the same value share one instance, as do coordinates equal to the one created just before.
- The handle map, the object map, block entity lists, and SPLINE points and knots are kept in arrays without boxing. To callers they still look like ordinary `Map`s and `List`s.
- The default extrusion direction (0, 0, 1) shares one array, and small code values are kept in bytes.

Read speed is unchanged (JMH: example_2007.dwg 9.1 ms, Dynblocks.dwg 74.5 ms).

## 4. Memory of the conversion command

The smallest heap (`-Xmx`) with which `java -jar jdwgparser.jar <file> <output.png>` (long side 2000 px) succeeds, found by binary search in 8 MB steps.

| File | Size | At first | Now |
|---|---|---|---|
| Dynblocks.dwg (R2018) | 2.2 MB | 47 MB | 23 MB |
| cold-rolled-steel-production.dwg (R2007) | 5.7 MB | 135 MB | 55 MB |
| ferrari_1.dwg (R2007) | 6.7 MB | 135 MB | 55 MB |
| fish_processing_plant.dwg (R2007) | 14.2 MB | 310 MB | 111 MB |

How it was reduced (the output images are pixel-identical to the first ones):
- **Passing objects on as they are read:** objects read with `DwgReader.stream` go straight to the drawing model, and no document is built (`DocumentDrawing.Builder`).
- **Not collecting shapes:** the renderer creates shapes per drawing step and draws them at once.
- **Releasing the file bytes:** for R2004 and later files, the file bytes are released after the sections are extracted.
- **Fixed-size caches:** the handle reference cache and the coordinate cache have a fixed size.

The peak memory is now set by the raw Objects section while reading (24 MB for this file) and the drawing model.

**Image size:** a PNG needs the whole image (width × height × 4 bytes) in memory, so doubling the size quadruples the image memory. SVG and PDF do not depend on the size.

| Long side | PNG (example_2000.dwg) | SVG, PDF |
|---|---|---|
| 2000 px | 39 MB | 23 MB |
| 4000 px | 87 MB | |
| 8000 px | 231 MB | |
| 16000 px | 823 MB | 23 MB |

**Tiles (`--split`) and merging (`merge`):** results for the same 16000×12807 px PNG (example_2000.dwg).

| Mode | Heap needed | Time |
|---|---|---|
| One image | about 1 GB (stops before drawing at 900 MB) | 5.1 s |
| `--split` (56 tiles of 2048 px) | 64 MB | 3.7 s |
| `merge` (56 → one image) | 32 MB or less | 4.7 s |

- **Differences in the result:** at around 2000 px, the merged PNG is pixel-identical to the one drawn as one image. At 16000 px, 3,864 of 200 million pixels differ by at most 7/255. Each strip is drawn with shifted coordinates, which changes Java2D's anti-aliasing rounding: a few pixels along diagonal edges.
- **Time:** tiles are faster because ImageIO's PNG compression in one-image mode is slow. Strips are 32 MB each, so for very wide images with many strips, tiles become slower.

## 5. How to reproduce

The samples folder is set with `-Ddwg.samples` or `DWG_SAMPLES` (default `samples`).

```sh
# Tests: read checks, damaged-file regressions (RobustnessTest), agreement between versions
mvn test

# Success table (several folders may be given)
java -cp target/classes:target/test-classes io.dwg.tools.SuccessReport samples

# Fuzzing: -Dseed, -Druns, -Dmaxsize (bytes), -Dtimeout (ms); reproduce one case with -Donly=N -Dcase=file
java -Xmx1g -Dseed=1 -Druns=3000 -cp target/classes:target/test-classes io.dwg.tools.ReadFuzz samples

# Benchmark (JMH; jmh-core, jopt-simple, commons-math3 on the classpath)
java -cp target/classes:target/test-classes:<jmh classpath> org.openjdk.jmh.Main ReadBenchmark -prof gc
```

On Windows, use `;` as the classpath separator.
