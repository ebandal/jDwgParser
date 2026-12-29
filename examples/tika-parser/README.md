# jDwgParser Tika parser

A parser that extracts the text and metadata of DWG files (R13 to R2018) in [Apache Tika](https://tika.apache.org/). If your document management system or search engine (Solr, Elasticsearch and so on) indexes files with Tika, just put this jar on the classpath and the text of DWG drawings becomes searchable.

## What it extracts

- **Body:** the drawing's text, one paragraph (`<p>`) per text.
  - Covered: TEXT, ATTRIB (block attributes), MTEXT, table cells and multileaders.
  - Text in model space, layouts and blocks is all included.
  - MTEXT formatting codes (font, height, line breaks and so on) are stripped, leaving only the human-readable text.
- **Metadata:**
  - `Content-Type`: `image/vnd.dwg`
  - `dwg:version`: `R2000`, `R2018` and so on
  - `dwg:objects`: the number of objects
  - `dwg:readIssues`: the number of parts that could not be read. In a damaged file the rest is still read.

## Usage

First install the library from the repository root, then build this project.

```sh
mvn install            # repository root
cd examples/tika-parser
mvn package            # target/jdwgparser-tika-0.3.0.jar
```

Tika finds parsers through `META-INF/services`, so putting both jars (`jdwgparser`, `jdwgparser-tika`) on the classpath is enough.

```java
AutoDetectParser parser = new AutoDetectParser();
BodyContentHandler text = new BodyContentHandler(-1);
Metadata metadata = new Metadata();
try (InputStream in = Files.newInputStream(Paths.get("drawing.dwg"))) {
    parser.parse(in, text, metadata, new ParseContext());
}
System.out.println(metadata.get("dwg:version") + ": " + text);
```

You can also call it directly, as in `new DwgParser().parse(...)`. `setMaxBytes(long)` sets the memory limit for one file; the default is 512 MB.

## With Tika's standard parsers

`tika-parsers-standard-package` also has a DWG parser, but it reads only the summary information (title, author and so on). If both parsers are on the classpath, choose one in `tika-config.xml`. For example, exclude DWG from the standard parser bundle and add this parser:

```xml
<properties>
  <parsers>
    <parser class="org.apache.tika.parser.DefaultParser">
      <mime-exclude>image/vnd.dwg</mime-exclude>
    </parser>
    <parser class="io.dwg.tika.DwgParser"/>
  </parsers>
</properties>
```

## Tests

`DwgParserTest` checks with the drawings in the repository's `samples` folder (changeable with `-Ddwg.samples`):
- text and metadata extraction
- that `AutoDetectParser` picks this parser automatically
- that files that are not DWG are rejected with `TikaException`
