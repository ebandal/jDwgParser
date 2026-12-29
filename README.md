# jDwgParser

**At a glance**
- **What:** A pure Java tool and library that reads AutoCAD DWG drawings (R13 to R2018), converts them to PNG, SVG or PDF, and saves them as DWG files of the same or another version. No AutoCAD needed.
- **Runs on:** Java 8 or later, on Windows, Linux and macOS. No external dependencies.
- **One command:** `java -jar jdwgparser-0.3.0.jar drawing.dwg` writes `drawing.png`. Add `--json` for machine-readable results.
- **Get it:** Download the jar and its SHA-256 checksum from the repository's Releases, or build it yourself with `mvn package`.
- **License:** Free for noncommercial use. Commercial use, including any use in a company, needs a commercial license (US$490 a year or US$1,490 once, 30-day evaluation). See [LICENSING.md](LICENSING.md).

## Examples

The images below are public DWG drawings converted to PNG with jDwgParser's conversion command, unretouched.

```sh
java -jar jdwgparser-0.3.0.jar drawing.dwg drawing.png --size 1600
```

<table>
<tr>
<td width="47%"><img src="doc/images/bulacan-three-bedroom-house-floor-plan.png" alt="Three-bedroom house floor plan: walls, doors, furniture, dimensions, text, hatches"></td>
<td><img src="doc/images/overhead-travelling-crane-in-shed.png" alt="Overhead travelling crane in a shed: trusses, solid fills, hatches"></td>
</tr>
<tr>
<td>House floor plan: dimensions, text, hatches, blocks (furniture, fixtures)<br>AutoCAD 2018 format · <a href="https://blocks.draftsperson.net/download/bulacan-three-bedroom-house-floor-plan/">original drawing</a></td>
<td>Overhead crane in a shed: trusses, solid fills, hatches<br>AutoCAD 2018 format · <a href="https://blocks.draftsperson.net/download/overhead-travelling-crane-in-shed/">original drawing</a></td>
</tr>
<tr>
<td colspan="2"><img src="doc/images/pedestrian-suspension-bridge-over-river.png" alt="Elevation and site plan of a pedestrian suspension bridge"></td>
</tr>
<tr>
<td colspan="2">Pedestrian suspension bridge, elevation and site plan: tree blocks, dimensions, linetypes<br>AutoCAD 2000 format · <a href="https://blocks.draftsperson.net/download/pedestrian-suspension-bridge-over-river/">original drawing</a></td>
</tr>
</table>

Drawings from [blocks.draftsperson.net](https://blocks.draftsperson.net/) ([terms of use](https://blocks.draftsperson.net/license/)). The DWG files are not in this repository; download them from the "original drawing" links.

## Converting with one command

Converts DWG files to PNG, SVG or PDF. All you need is Java 8 or later.

```
java -jar jdwgparser.jar <input.dwg | input-folder> [output] [options]
java -jar jdwgparser.jar merge <name.tiles> [output.png]
```

### Common examples

```sh
java -jar jdwgparser.jar drawing.dwg                          # drawing.png (the drawing's paper size, 300 dpi)
java -jar jdwgparser.jar drawing.dwg out.pdf                  # format from the output extension (png, svg, pdf)
java -jar jdwgparser.jar drawing.dwg --scale 1/4              # a quarter of the default size
java -jar jdwgparser.jar drawing.dwg --dpi 150                # paper size, 150 dpi
java -jar jdwgparser.jar drawing.dwg --size 4000              # long side 4000 pixels
java -jar jdwgparser.jar drawing.dwg --background white       # black lines on white
java -jar jdwgparser.jar drawings/ images/                    # every .dwg in the folder (subfolders included)
java -jar jdwgparser.jar drawing.dwg --px-per-unit 1 --split  # full size (1 unit = 1 pixel) in tiles
java -jar jdwgparser.jar merge drawing.tiles                  # tiles into one drawing.png
```

### Where the output goes

| Output argument | Result |
|---|---|
| Omitted | A `.png` with the same name next to the input. Example: `drawing.dwg` → `drawing.png` |
| A file (`out.png`, `out.svg`, `out.pdf`) | That file. The extension sets the format |
| A folder | Same names inside that folder. If the input is a folder, its subfolder structure is kept |

You can also set the format directly with `--format png|svg|pdf`.

### Size

First choose one size basis. Without any, the default is `--dpi 300`.

| Option | Meaning |
|---|---|
| `--dpi N` | Fits the paper size stored in the drawing (the model space layout) at N dpi. Giving this option for a drawing without paper information is an error |
| `--px-per-unit N` | N pixels per drawing unit. `1` is the drawing's own size (1 unit = 1 pixel) |
| `--size N` | Fits the long side to N pixels |

For drawings without paper information the default is `--px-per-unit 1`.

Then `--scale F` shrinks (or enlarges) the result: it multiplies the size chosen above by F.
- **Values:** a fraction such as `1/2`, `1/4`, `1/8`, `1/16`, or a decimal such as `0.3`. Greater than 0 and at most 64.
- **Margins:** shrink by the same factor.
- **Memory:** PNG memory shrinks with the square of F, so `1/4` uses 1/16.

For example, an A4 drawing is 3508×2145 px by default; `--scale 1/4` gives 877×537 px and `--scale 1/16` gives 219×134 px.

### Layouts

Without this option the model space is drawn. `--layout NAME` draws a layout instead: its sheet of paper with what its viewports show.

```bash
java -jar jdwgparser.jar drawing.dwg sheet.pdf --layout "ISO A1"
```

- **Name:** upper and lower case count the same. For a name the drawing does not have, the message lists its layouts; `--json` lists them for every conversion.
- **Size:** `--dpi N` uses the paper of the layout.
- **Limit:** a viewport that shows the model shaded or without its hidden lines is drawn as plain lines, and the result line says so.

### Lineweights

Lines are as wide as their lineweight when the drawing is set to show lineweights (LWDISPLAY); else every line is one pixel wide. `--lineweights on` or `--lineweights off` decides it for all drawings.

A lineweight is a width on paper: with `--dpi N` a line of 0.5 mm is 0.5 mm of the paper at N dpi. With `--size` and `--px-per-unit` the picture is taken as the whole paper of the drawing, or as 96 dpi when the drawing has no paper.

### Fonts

Texts in a shape font (`romans.shx`, `txt.shx`, `whgtxt.shx` ...) are drawn with it when the font file is found: in the folders given with `--fonts DIR` (several are separated by `;` on Windows, `:` elsewhere), then in the folder of the drawing. The fonts are not part of this library; a CAD program has them in its `Fonts` folder.

```bash
java -jar jdwgparser.jar drawing.dwg --fonts "C:/Program Files/Autodesk/AutoCAD 2027/Fonts"
```

- **Not found:** `simplex.shx` of these folders stands for a shape font that is missing, and for a text style without a font; without that, a system font.
- **TrueType:** the font of a text is looked for in the same folders, then among the fonts installed on the computer (by family and style, then by file name). If it is not found, a system font in the same style stands for it. So the picture can differ between computers; `Renderer.installedFonts = false` leaves the installed fonts out.

### Images

The picture of an IMAGE is not in the DWG file, only the path of its file. The file is looked for in the folders given with `--images DIR` (several are separated as for `--fonts`), then in the folder of the drawing: by the path in the drawing, seen from the folder, then by its name alone. PNG, JPEG, BMP and GIF are read, and TIFF with Java 9 or later.

Only files inside these folders are opened, so a drawing from somewhere else cannot make the program read other files or connect to a server. For a path such as `..\logos\a.png` or `N:\logos\a.png`, give the folder: `--images N:/logos`. A picture that is not found is drawn as its outline with its path.

### Large PNGs: one image or tiles

| Mode | Pros | Cons |
|---|---|---|
| One image (default) | Fast | The whole image (width × height × 4 bytes) must fit in memory |
| Tiles (`--split`) | Little memory whatever the image size | The drawing is scanned again for every strip, so many strips are slow |

A 16000×12807 px PNG as one image needs a heap of about 1 GB; `--split` needs 64 MB and `merge` 32 MB.

In one-image mode, if memory looks too small, the command stops before drawing and suggests `--split` or `--scale`. To raise the heap, run `java -Xmx2g -jar ...`.

**Tiles (`--split`)**
- Saves tiles of `--tile N` pixels (default 2048). Tiles in the last row and column may be smaller.
- Tiles are named `name[column x row].png`, counted from 1. Example: `drawing[1x1].png`, `drawing[2x3].png` (second from the left, third from the top).
- A `name.tiles` file is written with the tiles, giving the full size and the tile count.

**Merging (`merge`)**
- `merge name.tiles [output.png]` joins the tiles into one PNG. Without an output it writes `name.png`.
- It reads and writes one row at a time, so it uses little memory and is not bound by Java's image size limit (about 46,000 px a side).

SVG and PDF use the same memory whatever the size, so they need no tiles.

### Other options

| Option | Meaning |
|---|---|
| `--background black\|white` | Background color. Black by default; `white` draws black lines on white |
| `--max-mb N` | Memory limit (MB) for reading one file |
| `-h`, `--help` | Usage |
| `--json` | Prints one JSON document instead of result lines. Also works with `merge` and `--version` |
| `--version` | One version line (version, build time, Java, OS) |

### Results and exit codes

Each file gets one result line.

```
ok      drawing.dwg -> drawing.png (877x537 px, paper 210 x 297 mm at 300 dpi x 1/4, 1327 ms)
failed  broken.dwg: ...
```

| Exit code | Meaning |
|---|---|
| 0 | All succeeded |
| 1 | Some or all failed |
| 2 | Argument error |

### Reading results from a program: `--json`

With `--json`, standard output carries a single JSON document, for scripts and AI agents that need to judge the result.

```json
{
  "tool": "jDwgParser",
  "version": "0.3.0",
  "status": 0,
  "converted": 1,
  "failed": 0,
  "files": [
    {
      "input": "drawing.dwg",
      "output": "drawing.png",
      "ok": true,
      "format": "png",
      "width": 825,
      "height": 538,
      "sizing": "paper 216 x 279 mm at 300 dpi x 1/4",
      "layout": null,
      "layouts": ["Layout1", "Layout2"],
      "entities": {"total": 47250, "decoded": 47170, "failedToDecode": 0, "unsupportedType": 80},
      "ms": 546
    }
  ],
  "license": "Free for noncommercial use; commercial use needs a license (LICENSE, LICENSING.md)."
}
```

- **`status`:** the same as the exit code.
- **Failed files:** carry `"ok": false` and an `error`. If any file fails, a `bugReport` line for bug reports is included too.
- **`entities`:** the drawing's total entity count, how many were drawn, how many failed to decode, and how many were skipped as unsupported types.
- **Tiles (`--split`):** a `tiles` field gives the tile count and the `.tiles` file.
- **Argument errors:** only status 2 and an `error`.

### Memory

Conversion hands objects to the drawing model as they are read and never holds the whole document. At the default size, a 14 MB drawing converts with `-Xmx111m`. Detailed measurements are in [RELIABILITY.md](RELIABILITY.md).

## Verifying the downloaded jar (SHA-256)

Each release ships a `jdwgparser-X.Y.Z.jar.sha256` file next to the jar. Use it to check that the jar you downloaded was not changed or corrupted on the way.

```sh
sha256sum -c jdwgparser-0.3.0.jar.sha256              # Linux, macOS: "OK" means the same file
Get-FileHash jdwgparser-0.3.0.jar                     # Windows PowerShell: compare the printed hash with the one in the .sha256 file (ignoring case)
certutil -hashfile jdwgparser-0.3.0.jar SHA256        # Windows cmd
```

## Versions and bug reports

The current version is **0.3.0**. The version rules (`MAJOR.MINOR.PATCH`) and the release procedure are in [VERSIONING.md](VERSIONING.md); changes per version are in [CHANGELOG.md](CHANGELOG.md).

```sh
java -jar jdwgparser-0.3.0.jar --version
# jDwgParser 0.3.0 (built 2026-12-29 23:00 UTC; Java 21.0.10; Windows 11 10.0 aarch64)
```

In the Java API, `io.dwg.api.Version.describe()` returns the same line.

When reporting a bug, please send:
1. The version line above. When a conversion fails, the command prints it at the end.
2. The full command you ran (with its options) and the `failed ...` message it printed.
3. The drawing if possible; otherwise its DWG version and file size.
4. What you expected and what happened.

## Quick start (Java API)

```java
DwgDocument doc = DwgReader.defaultReader().open(Paths.get("drawing.dwg"));
for (DwgLine line : doc.objects(DwgLine.class)) {
    System.out.println(line.start() + " -> " + line.end() + " on " + doc.layerOf(line).map(DwgLayer::name).orElse("?"));
}
doc.issues().forEach(System.out::println);   // anything that could not be read is listed here
```

- `open()` returns the document or throws `DwgReadException`: for an unsupported version, a structurally broken file, or an exceeded limit.
- In a partly damaged file the rest is read, and the damaged parts are reported through `issues()`.
- Limits are set with `maxBytes(long)` and `timeout(Duration)`. Details are in [RELIABILITY.md](RELIABILITY.md).

### Saving as DWG

```java
DwgDocument doc = DwgReader.defaultReader().open(Paths.get("drawing.dwg"));
DwgFileWriter writer = new DwgFileWriter(DwgVersion.R2004);      // R13, R14, R2000, R2004, R2007, R2010, R2013, R2018
Files.write(Paths.get("drawing-2004.dwg"), writer.write(doc));
writer.leftOut().forEach(System.out::println);   // objects that version cannot hold, so they were left out
writer.lost().forEach(System.out::println);      // values that version has no place for, so they were lost
```

- **Saving in the same version:** a file saved by AutoCAD, written back in the same version, gives every object the same bytes as the original file.
  To rewrite the whole file byte for byte, read it with `DwgReader.defaultReader().keepEncodings(true)` (uses more memory).
- **Saving in another version:** header variables, tables and objects are converted to the target version's format. Values that exist only in the target version were settled by comparing with copies of the same sample drawings that AutoCAD saved in that version.
- **Reports:** objects whose type has no format in the target version are left out and listed in `leftOut()`, together with the objects they own.
  Lost values are listed in `lost()`, and references to left-out objects in `nulledReferences()`.
- **Proxies:** by default no proxies are made; such objects are left out. `wrapAsProxies(true)` wraps them as proxy objects and proxy entities.

## Supported versions

| Version | Samples | Opened | Objects | Objects with problems |
|---------|---------|--------|---------|-----------------------|
| R13 | 1 | 1 | 5,785 | 0 |
| R14 | 4 | 4 | 1,550 | 0 |
| R2000 | 34 | 34 | 54,016 | 0 |
| R2004 | 29 | 29 | 163,136 | 0 |
| R2007 | 98 | 98 | 1,611,090 | 0 |
| R2010 | 19 | 19 | 4,294 | 0 |
| R2013 | 27 | 27 | 353,156 | 0 |
| R2018 | 21 | 21 | 51,390 | 0 |

Measured on 2026-11-26 with 233 sample drawings. R12 and earlier are not supported.
- **How it was measured, and damaged-file tests:** [RELIABILITY.md](RELIABILITY.md)
- **Which entities are drawn, and what is not yet:** [RENDERING.md](RENDERING.md)
- **Writing (`DwgFileWriter`):** writes all eight versions from R13 to R2018. The results are checked in two ways:
  - Opened directly in AutoCAD 2027: all 190 files, both same-version saves and conversions between versions, open with 0 AUDIT errors.
  - 490 sample copies that AutoCAD saved in other versions are rewritten in the same version: all of about 335,000 objects in R2004 to R2018 match what AutoCAD wrote.
  - **Not yet supported:** AutoCAD writes the model of ACIS solids (REGION, 3DSOLID, BODY) in a different form per version. In these three cases the entity is left out and listed in `leftOut()`:
    - an R2004-or-later model saved as R2000 or earlier
    - an R2013-or-later model saved as R2010 or earlier
    - an R2010-or-earlier model saved as R2013 or later

## Building

Requirements: a JDK 11 or later to build (the build checks against the Java 8 API with `--release 8`, which an older JDK cannot do); the jar it makes runs on Java 8 or later. Maven is optional: the Maven Wrapper in the repository (`mvnw`, `mvnw.cmd` on Windows) downloads and uses Maven 3.8.7.

```bash
./mvnw clean package               # runs the tests, then builds the jar (Windows: mvnw.cmd clean package)
./mvnw clean package -DskipTests   # the jar only, without tests
```

With Maven 3.6 or later installed, `mvn clean package` works too.

- **jar:** `target/jdwgparser-0.3.0.jar`. It contains the main class, so it works as is for [Converting with one command](#converting-with-one-command). It needs no other libraries to run.
  ```bash
  java -jar target/jdwgparser-0.3.0.jar drawing.dwg
  ```
- **Using it in another project:** put the jar on the classpath. The module name is `io.dwg`.
- **Compiling only:** `mvn clean compile` writes just the class files to `target/classes`.

### Tests

```bash
mvn test
mvn test -Ddwg.samples=/path/to/samples   # when the samples folder is elsewhere (or the DWG_SAMPLES environment variable)
```

The tests use sample drawings. By default they look for `samples` in the working folder; without it, tests that need samples are skipped. Diagnostic tools are described in [TESTING.md](TESTING.md).

## License

Free for noncommercial use; commercial use, including any use in a company, needs a commercial license (yearly subscription or one-time purchase).
- **Terms:** [LICENSE](LICENSE) is the PolyForm Noncommercial License 1.0.0 plus a 30-day evaluation grant.
- **Explanation and prices:** what is free, prices and evaluation are in [LICENSING.md](LICENSING.md).
- **Earlier license:** copies published under GPLv3 before 2026-11-26 remain under those terms.

## Contributing

Bug reports and feature requests are welcome as issues. For what to send, see [Versions and bug reports](#versions-and-bug-reports).
- **Pull requests:** code contributions (PRs) are not accepted; open PRs are closed.
- **Code in issues:** code attached to an issue is used for reference only; fixes are written by the maintainer.
- **Attached drawings:** drawings attached to reproduce a problem are used only to investigate it, never published or used elsewhere.

## 한국어 안내

jDwgParser는 AutoCAD DWG 도면(R13~R2018)을 읽어 PNG, SVG, PDF로 바꾸고 다른 DWG 버전으로 저장하는 순수 Java 라이브러리이자 도구입니다. 비영리 사용은 무료이고, 기업 등 영리 목적의 사용은 상용 라이선스가 필요합니다([LICENSING.md](LICENSING.md)). 한국어 문의도 이슈로 받습니다.
