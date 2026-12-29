# Rendering a drawing to PNG

`io.dwg.render.tool.RenderTest` draws the model space of a DWG file to a PNG, so that the result of parsing can be checked by eye. It is not an automated test: you run it and look at the images.

The files are read with `DwgReader`, so what you see is what `DwgDocument` contains.

| Version | State |
|---|---|
| R2000 (AC1015) | Verified: every sample renders pixel for pixel like the reference reader described below |
| R14 (AC1014), R2004 (AC1018), R2007 (AC1021), R2010 (AC1024), R2013 (AC1027), R2018 (AC1032) | Every sample renders pixel for pixel like the same drawing saved as R2000 (`VersionCompare`). The one exception, `samples/2010/Leader.dwg`, contains one leader more than the other versions |
| R13 (AC1012) | `samples/example_r13.dwg` renders like its R2000 counterpart except for 8 pixels: R13 stores the hatch as single lines |
| R12 and older (AC1009 and before) | Not supported: these files have a different structure and `DwgReader` rejects them |

The other versions are checked against R2000, not against a reference reader of their own, so a value that is wrong in the same way in every version would not be noticed.

## How this relates to the rest of the library

`DwgReader` → `DwgDocument` → `DocumentDrawing.from(doc)` → `Renderer`.

`DocumentDrawing` turns a `DwgDocument` into the small model the renderer draws (`io.dwg.render.model`): layers, blocks, and the entities of the model space and of each block.

The package `io.dwg.render.r2000` is a second, independent reader for R2000 files only. It accepts an object only if its data ends exactly where the object header says, so its values are used as the reference that `DwgReader` is checked against (`ReaderCheck`, `RenderCompare` and the tests). The renderer no longer depends on it.

| Package | Content |
|---|---|
| `io.dwg.render` | PNG renderer (`Renderer`), `DocumentDrawing`, curve and text helpers |
| `io.dwg.render.model` | `Drawing`, `Layer`, `BlockHeader`, `entity/*` |
| `io.dwg.render.r2000` | Reference reader for R2000: bit stream reader, object map scanner, entity and table decoders |
| `io.dwg.render.tool` | Runnable classes: `RenderTest`, `RenderCompare`, `VersionCompare`, `ReaderCheck`, `EntityStats`, `ObjectStats` |

## What is drawn

| Group | Supported |
|---|---|
| Curves | LINE, CIRCLE, ARC, ELLIPSE, SPLINE, LWPOLYLINE, old-style POLYLINE (2D and 3D), RAY and XLINE (cut at the edges of the picture, which they do not widen), MLINE, LEADER and MULTILEADER (with arrow heads, hook line and landing), POINT |
| Faces | 3DFACE, polyface and polygon mesh (edges), SOLID/TRACE (filled) |
| By their stored graphics | MESH, surfaces, HELIX, objects of other applications (spec chapter 29); left out when the file has no graphics for them |
| Hatch | HATCH (solid fill, pattern lines, gradients) |
| Text | TEXT, MTEXT, ATTRIB, ATTDEF (its tag; in a block reference only a constant one, with its value), the text of a MULTILEADER with its frame; the background and frame of an MTEXT |
| Tolerances | TOLERANCE: its boxes, symbols and texts |
| Images | IMAGE: its picture when the file is found in `Renderer.imageFolders` (clip boundary, brightness, contrast, fade, transparency), otherwise its outline with the path of its file; its frame unless IMAGEFRAME is 0 or 2. WIPEOUT: hides what is drawn before it; its frame unless WIPEOUTFRAME is 0 |
| References | INSERT and MINSERT (block is expanded, once per grid cell), DIMENSION (dimension block is expanded), the block of a MULTILEADER with its attribute texts, ACAD_TABLE (its block is expanded) |
| Appearance | Entity, layer and block colors, as index, RGB value or color book color; linetypes (dashes, gaps, dots, and the texts and shapes in them when their font or shape file is found; scaled by LTSCALE and the entity's scale; continuous where the pattern is shorter than 3 pixels); widths of 2D polylines; lineweights of entities and layers, when the drawing shows them (LWDISPLAY) or `Renderer.lineweights` is set; frozen or switched-off layers are hidden |

The entities are drawn in the draw order of the file: that of their handles, or the one the SORTENTSTABLE of their block gives. A later one covers an earlier one.

An external reference (xref) is drawn as the path of its file, even if the file is there.

A clipped block reference (XCLIP) is drawn within its boundary, but its front and back clip distances are not used.

A layout is drawn when `Renderer.layout` is set (`--layout NAME`); otherwise the model space is.
- The picture is the sheet of paper, without a margin. What lies outside of it is cut.
- A VIEWPORT shows the model space even when its own layer is off or frozen; only its frame is hidden then. One that is switched off has only its frame.
- A VIEWPORT can look from any side, parallel or in perspective. When it does not look from above:
  - The model is drawn as lines, and nothing hides what is behind it. Hatches, texts and pictures are areas from every side; SOLIDs, TRACEs and wide polylines only when seen straight, otherwise their outlines are drawn. A WIPEOUT still covers what is drawn before it.
  - Lines, circles, arcs, polylines, points and SOLIDs with a thickness have their sides. TEXT has none.
  - Entities drawn from the graphics stored for them (AEC objects, for instance) can look flat: the file may only have their picture from above.
- Shading, hidden-line removal and the front and back clip distances of a viewport are not used. `Renderer.shadedViewports` counts the viewports set to be shown shaded or with hidden lines.
- Layers set not to be plotted are not drawn in a layout. Plot styles (CTB, STB) are not used.

Not drawn yet: underlays, the lineweights of table borders. SHAPE entities are drawn when their shape file is found, and left out otherwise. Shape fonts (SHX, with big fonts) are drawn when `Renderer.fontFolders` has their files, and TrueType fonts also when they are installed (`Renderer.installedFonts`); otherwise a system font stands for them. The formatting codes of an MTEXT are drawn, but not its columns, nor the space before and after paragraphs. Vertical text is drawn horizontally; an MTEXT with drawing direction 3 has its lines beside each other, but in a shape font below each other. Spline-fit old-style polylines are drawn through their fit points as straight segments.

## Running it

Build first:

```bash
mvn compile
```

Then:

```
java -cp target/classes io.dwg.render.tool.RenderTest [-reference] [file or folder] [output folder]
```

Without arguments it reads every `.dwg` in `samples/2000` and writes a PNG of the same name to `target/render`. With `-reference` the files are read with the R2000 reference reader instead of `DwgReader`.

```bash
java -cp target/classes io.dwg.render.tool.RenderTest                             # samples/2000 → target/render
java -cp target/classes io.dwg.render.tool.RenderTest samples/example_2000.dwg    # one file → target/render
java -cp target/classes io.dwg.render.tool.RenderTest my-drawings out             # a folder → out
```

In an IDE, run `src/io/dwg/render/tool/RenderTest.java` as a Java application and pass the arguments as program arguments.

The first 6 bytes of a file tell its version. A file that starts with `AC1015` is R2000. The summary line shows the version `DwgReader` detected.

## Reading the output

One summary line is printed per file.

```
TS1.dwg [R2000] : entities=133, decoded=88, failed=0, layers=3, blocks=11 | drawn=68, inserts expanded=7, hidden=0, missing blocks=0 -> TS1.png (949x2000)
```

| Field | Meaning |
|---|---|
| `entities` | All entities in the file, supported or not |
| `decoded` | Entities of a type the renderer draws |
| `failed` | Entities of such a type, and block headers, whose data `DwgReader` did not fill in. **Anything other than 0 is a reader bug** |
| `drawn` | Shapes actually drawn, after block expansion |
| `inserts expanded` | Block references that were expanded |
| `hidden` | Skipped because they are hidden (invisible entity, frozen or switched-off layer) |
| `missing blocks` | Block references skipped because the block is unknown or has nothing drawable |

`-> nothing to draw` means the file has no entity that can be drawn. `FAILED` means `DwgReader` could not read the file.

The image is a top view. Its longer side is 2000 pixels and the background is black.

`DwgReader` does not report an object it could only partly read, so `failed` catches only what is missing altogether, such as a line without an end point. Wrong values show up in the picture, or in `ReaderCheck` and `RenderCompare` below.

## When the picture looks wrong

- **Almost empty image**: if `decoded` is much smaller than `entities`, the drawing consists mostly of unsupported types. Use `ObjectStats` below to see which types it contains.
- **Lines are hard to see**: the drawing uses a dark color (color 18, for example). This is common in drawings made for a white background.
- **The drawing is a tiny dot**: a far-away entity or a very large text has stretched the extents.
- **Letter shapes and widths differ from the original**: the font of the drawing was not found, so a system font is used. Give its folder with `--fonts`, or install it.
- **A dense hatch appears as a translucent area**: when the pattern lines are closer than 3 pixels, a translucent fill is drawn instead of the lines.

## Other tools

These print numbers instead of pictures. They use the R2000 reference reader, not `DwgReader`, and read `samples/2000` when run without arguments.

```
java -cp target/classes io.dwg.render.tool.ObjectStats [file or folder]
java -cp target/classes io.dwg.render.tool.EntityStats [file or folder] [number of entities to print]
```

- `ObjectStats` counts every object in a file by type. `E` marks an entity, `O` a non-graphical object. `handle mismatches` and `failures` must be 0.
- `EntityStats` decodes the supported entities and prints how many succeeded and failed per type, and the extents of the model space. Give a number as the second argument to print the coordinates and properties of that many entities, which you can compare with a DXF of the same drawing.

## Checking DwgReader against the reference reader

Two tools compare `DwgReader` with the reader of `io.dwg.render.r2000` on R2000 files: `ReaderCheck` compares values, `RenderCompare` compares pictures.

### ReaderCheck

`ReaderCheck` reads the files with both readers and compares them object by object, under the same handle.

```
java -cp target/classes io.dwg.render.tool.ReaderCheck [file or folder]...
```

Without arguments it reads `samples/2000`. For each type it prints three numbers:

| Column | Meaning |
|---|---|
| `in files` | Objects of that type in the files |
| `right class` | Objects `DwgReader` returned under the same handle as the matching class |
| `values equal` | Objects whose compared values are equal |

Below the table it lists the first difference of each type. All three numbers of a row should be the same.

What is compared depends on the type: coordinates and sizes for LINE, CIRCLE, ARC, ELLIPSE, POINT, INSERT, SOLID, TRACE, 3DFACE, LWPOLYLINE (vertices) and SPLINE (control points); text, position and height for TEXT and MTEXT; name, color and frozen flag for LAYER; name and base point for BLOCK_HEADER. For ATTRIB, HATCH, DIMENSION, LEADER and polyface meshes no type-specific value is compared.

Every entity is also compared on its common values: entity mode, color, visibility, and the handles of its layer and (inside a block) its owner. INSERT and DIMENSION are compared on the handle of their block too.

### RenderCompare

`RenderCompare` renders each file twice, once from `DwgReader` and once from the reference reader, and counts the pixels that differ. It covers what `ReaderCheck` does not compare value by value: hatches, splines, attributes, polyface meshes, and how entities are grouped into blocks.

```
java -cp target/classes io.dwg.render.tool.RenderCompare [-out folder] [file or folder]...
```

Every file should be reported as `identical`. With `-out`, both images of a file that differs are written to that folder.

### VersionCompare

The samples hold the same drawings saved in several versions (`samples/2000/Arc.dwg`, `samples/2004/Arc.dwg`, ..., and `samples/example_<version>.dwg`). `VersionCompare` renders every file of every other version with `DwgReader` and compares the picture with the one of the R2000 file. For a pair that differs it lists the first values that differ.

```
java -cp target/classes io.dwg.render.tool.VersionCompare [-out folder] [samples folder]
```

With `-out`, both images of a pair that differs are written to that folder.

### Tests

Both comparisons run as tests on the sample drawings:

```bash
mvn test
```

The sample drawings are not part of the repository. Keep them in a local folder with the layout described above (`2000/`, `2004/`, ..., `example_<version>.dwg`) and either name it `samples` in the project folder or point to it with `-Ddwg.samples=<folder>` (for Maven: `mvn test -DargLine=-Ddwg.samples=<folder>`) or the environment variable `DWG_SAMPLES`. Without them the tests are skipped.

- `test/io/dwg/ReaderAgreementTest.java` fails if any object is missing, is of the wrong class or differs.
- `test/io/dwg/RenderAgreementTest.java` fails if any sample renders differently from the reference, or if `samples/example_2004.dwg` renders differently from `samples/example_2000.dwg` (the same drawing saved as R2004).
- `test/io/dwg/VersionAgreementTest.java` runs `VersionCompare` and fails if a sample of R13 to R2018 renders differently from its R2000 counterpart.

## Using it from code

```java
DwgDocument doc = DwgReader.defaultReader().open(Path.of("samples/example_2000.dwg"));
BufferedImage image = new Renderer().render(DocumentDrawing.from(doc));   // null if there is nothing to draw
ImageIO.write(image, "png", new File("example_2000.png"));
```

The same picture as vector graphics, with no other library (paths in output units, the longer side `imageSize`):

```java
Renderer renderer = new Renderer();
Drawing drawing = DocumentDrawing.from(doc);
Files.writeString(Path.of("example_2000.svg"), renderer.renderSvg(drawing));   // SVG 1.1
Files.write(Path.of("example_2000.pdf"), renderer.renderPdf(drawing));         // PDF 1.4, one page
```

Both draw what the PNG output draws (`VectorOutputTest`): fills, hatch patterns clipped to their boundary, translucent fills of dense patterns, lines one unit wide, and text as outlines.
