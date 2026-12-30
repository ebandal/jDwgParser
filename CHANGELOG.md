# Changelog

The version rules are in [VERSIONING.md](VERSIONING.md). The source of each version is found by its `vX.Y.Z` tag.

## Next version

## 0.3.0 (2026-12-30)

Much more of a drawing is drawn, and the jar runs on Java 8. The API and the command options of 0.2.0 work as before, but the pictures look different.

**Changed usage**
- Pictures of the same drawing differ from those of 0.2.0: more kinds of entities are drawn, so a picture can also cover a larger area, and texts are drawn in the fonts of the drawing when they are installed or in a font folder (`Renderer.installedFonts = false` leaves the installed ones out).
- The colors of the color indexes 9-255 are the lighter shades used in plots, e.g. 12 is (221, 0, 0), it was (189, 0, 0).
- A drawing that had "nothing to draw" because its entities were of a kind not drawn (RAY, MLINE, HELIX ...) is now converted.
- MULTILEADER: the key `SCALEHANDLE` of the context is gone, as there is no such handle (see "Reading and saving").
- The public field `ObjectHeaderData.colorHandle`, meant for the readers inside the library, is gone.

**Rendering**
- REGION, 3DSOLID and BODY are drawn (in plan view): the edges of their ACIS model (lines, arcs and ellipses, B-spline curves) and the isolines AutoCAD stores with it (spec §20.4.41). Before, they were not drawn at all.
- New package `io.dwg.acis`: `AcisReader` reads the records of an ACIS model from SAT text (R13 to R2000) or SAB bytes (R2004 on, ACIS 20800 to 22300 in the samples) and `AcisEdges` gives its edges as polylines. Faces are not filled, and a sphere or torus with no edges shows only its stored isolines.
- The isolines stored with an ACIS entity are drawn as what their type stands for: type 2 a circle and type 3 an arc through their 3 points (type 1, a line, as before). They were drawn as point chains, so a sphere looked like triangles.
- Entities whose own data the specification does not describe (MESH, the surfaces, HELIX, the objects of other applications) are drawn by the graphics stored with them (spec chapter 29). Before, they were not drawn. The picture is as fine as it was saved, and an object saved with only a box round it shows that box.
- MINSERT is drawn: its block once per cell of the grid (at most 100,000 cells beyond the first of each grid in one drawing, so that a damaged file ends).
- MULTILEADER is drawn: leader lines with their landing, and the text or block content, each in its own color, with arrow heads, the frame round the text and the attribute texts of the block.
- LEADERs with a spline path are drawn as curves; they were drawn as straight segments. LEADERs have their arrow head, sized by the dimension style or its overrides.
- Drawn for the first time: RAY and XLINE, MLINE, ACAD_TABLE, polygon meshes, ATTDEF, TOLERANCE (its boxes, symbols and texts), and the outline of IMAGE. RAY and XLINE do not widen the picture; a drawing with nothing else is no longer reported as empty.
- Linetypes, the widths of 2D polylines, gradient hatches, RGB colors (they were drawn in the foreground color or that of their index) and the fill of an MLINE are drawn.
- Entities are drawn in the draw order of the file (their handles, or the SORTENTSTABLE of their block). Before, all fills were drawn first, then patterns, lines and texts, so a fill meant to cover a line did not.
- A WIPEOUT hides what is drawn before it, and an MTEXT has its background and frame.
- Spline leaders of a MULTILEADER go smoothly to the end of their landing, straight ones without a dogleg go there without a bend, and all spline leaders follow a clamped cubic spline.
- An ATTDEF, and an attribute text in the block of a MULTILEADER, has the font of its text style; it was always drawn in a system font. A text style without a font is drawn with `simplex.shx` when the font folders have it.
- The frame of a MULTILEADER leaves room below the last line when its line spacing is exact.
- Solids and regions of R2004 and later files are drawn where they are. The first row of the transform of a SAB model was lost, so a moved or turned model was drawn without its transform.
- The first line of an MTEXT with exact line spacing is at the text height, whatever is in it (a high letter such as ² moved it down).
- Lines under, over and through a TEXT, ATTRIB or ATTDEF (`%%u`, `%%o`, `%%k`) are drawn. The lines under and over an MTEXT in a TrueType font are a little further from the letters, where they belong. Spaces after a centered or right-aligned text in a shape font count.
- A SPLINE defined by fit points is the cubic spline through them with its end tangents and knot parameterization; before, it was an approximation without tangents, and one with two points a straight line.
- An MTEXT or MULTILEADER text with drawing direction 3 has its lines beside each other (in TrueType fonts), and the frame of such a MULTILEADER its size.
- A block reference on a layer that is off still shows what its block has on other layers. It was hidden altogether, which is right for a frozen layer only.
- In the place of an external reference (xref), whose drawing is not read, its path is written: `Xref ` and the path, on the current layer. `DocumentDrawing.Builder.xrefLabel` sets another label, or null for nothing. An xref that is unloaded stays empty.
- Layouts are drawn: `--layout NAME`, or `Renderer.layout` with one of `Drawing.layouts`. The picture is the sheet of paper with the entities of the paper space and what its VIEWPORTs show of the model: moved, scaled, turned (twist), cut at the window or at its clip entity, without the layers frozen in that viewport, and with dashes as long as on the paper when PSLTSCALE is set. Without a layout the model space is drawn, as before. Viewports that look from the side, from below or in perspective show the model in three dimensions, as lines: SOLIDs and wide polylines are filled only when seen straight, thickness gives entities their sides, and nothing hides what is behind it. `Renderer.shadedViewports` counts the viewports the file shows shaded or with hidden lines, and the command reports them.
- A DIMENSION made in a turned UCS is drawn in the plane of that UCS; its picture was drawn as if it lay in the XY plane of the world.
- The texts and shapes in a linetype (`GAS_LINE`, `ZIGZAG`, `TRACKS`, fences ...) are drawn, and SHAPE entities, when the file of their font or shapes is found (`--fonts DIR`, `Renderer.fontFolders`). `Drawing.linetypes` has `Linetype` objects.
- A linetype is laid along circles, full ellipses and closed polylines a whole number of times, along the arcs of a polyline from the right end, and begins with a dot where its pattern does. It does not grow with a block reference, and 3D polylines have none.
- The vertices of an old-style polyline are taken in the order of the polyline. A curve-fit one was drawn with lines back and forth, as the vertices the fit adds have later handles.
- The `--json` output of a conversion has `layout` and `layouts` (the names of all layouts).
- Spaces at the end of a line of an MTEXT have no line under, over or through them.
- A clipped block reference (XCLIP) is drawn inside its clip boundary only, or outside an inverted one, with its attributes; in SVG and PDF too. What is clipped away does not widen the picture.
- The attributes of a MINSERT are drawn in each cell of its grid; they were drawn in the first one only.
- The picture of an IMAGE is drawn (PNG, JPEG, BMP, GIF; TIFF with Java 9 or later) in PNG, SVG and PDF, with its clip boundary, brightness, contrast, fade and transparency. Its file is looked for in the folder of the drawing and those of `--images DIR` (`Renderer.imageFolders`), by its path in the drawing, then by its name; files outside these folders are never opened. A picture that is not found is its outline with its path. Frames are left out when IMAGEFRAME is 0 or 2 (RASTERVARIABLES, spec §20.4.91, is read: `value("DISPLAYFRAME")`).
- A PNG is no longer refused for want of memory ("more than the memory left") while memory that is not used any more could be freed for it.
- The fields of IMAGEDEF (spec §20.4.81) are read: `value("FILEPATH")`, `SIZE`, `ISLOADED`, `RESUNITS`, `PIXELSIZE`.
- A LEADER to a text or tolerance has its hook line, and the line under a text placed above it.
- Entities with a color book color have its RGB color (from the DBCOLOR object) instead of the nearest color index.
- Lineweights are drawn when the drawing is set to show them (LWDISPLAY), or with `--lineweights on` (`Renderer.lineweights`); `off` draws all lines one pixel wide, as before.
- Texts are drawn in their shape font (SHX), big fonts for Korean, Chinese and Japanese included, when its file is found: `--fonts DIR`, the folder of the drawing, or `Renderer.fontFolders`. The library has no fonts of its own.
- Texts in a TrueType font are drawn in it, when it is in one of these folders or installed on the computer (`Renderer.installedFonts`, on by default), scaled so that its letter A has the text height. Before, one system font stood for all of them, so pictures can change.
- TEXT and MTEXT are placed more exactly: MTEXT lines start and end with their letters, "middle" and "bottom" use the height of the letters, and an MTEXT has the width factor and slant of its style.
- The formatting codes of an MTEXT are drawn: height, width, slant, tracking, color and font within the text, bold and italic, lines under, over and through it, stacked text (fractions, tolerances, superscripts), and the alignment, indents, tabs and line spacing of paragraphs. Before, all of a text had one height, color and font.
- Entities and layers of R13 and R14 drawings, which have no lineweights, now have "by layer" and "default". They had 0, so a drawing saved as R2000 or later had all lines set to 0.00 mm.

**Reading and saving**
- MULTILEADER: the handles were read one place off (`STYLE` gave the line type, `TEXTSTYLE` the MLEADERSTYLE), and an entity with block content gave a "read past the end" issue. The key `SCALEHANDLE` of the context is gone (there is no such handle), and `BLOCK` of the entity is always there, null without a block.
- MULTILEADER of R2010 and later: the list after the block settings is read as the block's attribute texts (`BLOCKLABELS`), not as arrow heads.
- R2004 and R2007 entities with a color book color (AcDbColor): the color handle is read from and written to the handle stream (spec §2.11). It was read from the data, so the entity was lost with an issue such as "Invalid BD opcode 11"; one R2007 drawing loses 275 fewer hatches.
- The fields of SPATIAL_FILTER (spec §20.4.94) are read: `value("CLIPBOUNDARY")`, `EXTRUSION`, `ORIGIN`, `DISPLAYBOUNDARY`, `FRONTCLIP`, `BACKCLIP`, `INVERSEBLOCKTRANSFORM`, `CLIPTRANSFORM`. It is saved from its bytes, as before.
- New class `DwgSortEntsTable`: SORTENTSTABLE (spec §20.4.93) is read, with its block, entities and sort handles. It is saved from its bytes, as before.
- `DwgPolylineMesh.isMClosed()` and `isNClosed()` test the right flags (1 and 32).
- BODY of R2007 and later is read without a history handle, which gave a "read past the end" issue.

**Compatibility**
- The jar now runs on Java 8 or later (it needed Java 11). This lets it be used where only a Java 8 runtime is available, such as some LibreOffice installations. Building still needs a JDK 11 or later.

**Documentation**
- README, LICENSING, VERSIONING, RELIABILITY, TESTING, this changelog and the Tika example's README are now written in English.

**Build**
- Fixed the Maven Wrapper (`mvnw`, `mvnw.cmd`) failing with `ClassNotFoundException` in a fresh clone. The script now downloads and uses Maven 3.8.7 without a jar.
- The release procedure (VERSIONING.md) now gives the command to create the checksum file in Windows PowerShell.

## 0.2.0 (2026-12-05)

**Saving as DWG (new)**
- Saves a read drawing as a DWG file (`DwgFileWriter`), in eight versions: R13, R14, R2000, R2004, R2007, R2010, R2013 and R2018. Both the same version and other versions work.
- **Same version:** for files saved by AutoCAD, every object comes out with the same bytes as the original (490 AutoCAD copies, about 335,000 objects).
  Read with `DwgReader.keepEncodings(true)`, the whole file is the same byte for byte.
- **Other versions:** header variables, tables and objects are converted to the target version's format. Classes not in the spec are carried as follows:
  - Visual styles and materials: converted field by field.
  - 78 classes that AutoCAD writes the same way across versions: carried as they are.
- **Reports:** objects the target version cannot hold are left out and listed in `leftOut()`; lost values are listed in `lost()`. Proxies are made only with `wrapAsProxies(true)`.
- **Checks:** in AutoCAD 2027, all 190 same-version saves and conversions open, with 0 AUDIT errors.
- **Limits:** AutoCAD writes the model of ACIS solids (REGION, 3DSOLID, BODY) in a different form per version. In these cases the entity is left out and listed in `leftOut()`:
  - an R2004-or-later model saved as R2000 or earlier
  - an R2013-or-later model saved as R2010 or earlier
  - an R2010-or-earlier model saved as R2013 or later

**Reading**
- Fixed misreading the classes of files saved by recent AutoCAD versions. The spec gives a class's DWG version and maintenance version as BS, but they are BL. In files where the value exceeds 255 (e.g. R2013/R2018 saved by AutoCAD 2027), the classes after it were misaligned.
- Newly read types: MLEADERSTYLE, TABLECONTENT, TABLEGEOMETRY, ARC_DIMENSION (arc length dimension). ARC_DIMENSION is now drawn too.
- Other improvements:
  - R2018 multi-line attributes: the handle references of the MTEXT inside the attribute are read.
  - R14 dictionary flags are read.
  - The R2013+ data storage section is read to its declared size.

## 0.1.0 (2026-11-26)

The first version, set when versioning was introduced. Earlier records (RELEASE_NOTES.md) are in the git history.

**License**
- Changed from GPLv3 to the PolyForm Noncommercial License 1.0.0 plus a 30-day evaluation. Noncommercial use is free; commercial use needs a commercial license ([LICENSING.md](LICENSING.md)).
- The annual subscription is US$490/year and the one-time purchase US$1,490, per organization, including running it in your own web services.
- The jar contains `META-INF/LICENSE`.

**Reading**
- Reads DWG from R13 to R2018. 233 of 244 samples open without problems ([RELIABILITY.md](RELIABILITY.md)).
- In damaged files the rest is read, and the unreadable parts are reported through `issues()`. Read limits are set with `maxBytes` and `timeout`.

**One-command conversion** (`java -jar jdwgparser-0.1.0.jar`)
- **Formats:** converts to PNG, SVG and PDF, one file or a whole folder.
- **Size:** the basis is one of `--dpi` (the drawing's paper), `--px-per-unit` (original) or `--size` (long side), optionally multiplied by a reduction such as `--scale 1/4`.
- **Large PNGs:** drawn as one image or with `--split` (tiles `name[column x row].png`). Tiles are joined into one image with `merge`.
- **Version:** shown with `--version`; when a conversion fails, the version line for bug reports is printed.
- **`--json`:** prints the result as a single JSON document, with each file's success, image size, tiles and entity counts (drawn, failed, unsupported types), easy for scripts and AI agents to read.
- **Memory:** objects are drawn as they are read, so even a 14 MB drawing converts with `-Xmx111m`.

**Fixed bugs**
- With a small heap, a document with 0 objects was returned without an error. It now fails with a read error.
- `DwgDocument.entities()` threw `ClassCastException` for drawings with entities of unsupported types.
