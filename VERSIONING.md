# Versioning

jDwgParser versions are three numbers, `MAJOR.MINOR.PATCH`, following [Semantic Versioning 2.0.0](https://semver.org/). The first version is **0.1.0**.

## Where to see the version

| Where | How |
|---|---|
| Command | `java -jar jdwgparser-0.2.0.jar --version` → `jDwgParser 0.2.0 (built 2026-11-26 08:18 UTC; Java 21.0.10; Windows 11 10.0 aarch64)` |
| Failed conversion | When something fails, the same line is printed at the end as the line to attach to a bug report |
| Java API | `io.dwg.api.Version.number()`, `built()`, `describe()` |
| jar | The file name `jdwgparser-0.2.0.jar`, and `Implementation-Version` in `META-INF/MANIFEST.MF` |

The single source of the version is `<version>` in `pom.xml`. The build puts this value and the build time into `io/dwg/version.properties` and the manifest. The version number is not written anywhere else.

## When to raise which number

Two things are sold: the **conversion command** and the **Java API**. If a change applies to either, raise the number.

| Number | When | Examples |
|---|---|---|
| PATCH (`0.1.0` → `0.1.1`) | Bug fixes; usage stays the same | Fixing a drawing that could not be read, fixing a wrongly drawn line, using less memory |
| MINOR (`0.1.x` → `0.2.0`) | New features; existing usage keeps working | A new command option, a new output format, a newly read entity type, a new public method |
| MAJOR (`0.x` → `1.0.0`, then `1.x` → `2.0.0`) | Changes that break existing usage | Renaming or changing the meaning of a command option, changing the default output size, removing a public method or changing its signature, raising the minimum Java version |

**Before 1.0.0 (0.x):** changes that break usage are released by raising **MINOR** too (`0.1.x` → `0.2.0`). A version that raises only PATCH keeps usage the same even before 1.0.0, so customers can upgrade within `0.1.x` safely. Breaking changes are listed separately in the CHANGELOG under **Changed usage**.

**1.0.0:** released when we can promise not to change the command options and the public API any more.

**Output images:** a different result for the same drawing with the same options is also a change. If it comes from a bug fix, raise **PATCH**; if it changes the intended look, such as the default size, colors or margins, raise **MINOR** (**MAJOR** after 1.0.0).

## Builds between releases: `-SNAPSHOT`

- **Right after a release:** set the pom version to the next planned version with `-SNAPSHOT` appended (e.g. `0.1.1-SNAPSHOT`).
- **Development builds:** every jar built in between is a `-SNAPSHOT`. A `-SNAPSHOT` in a bug report means it is not a release; the build time tells which build it is.
- **Jars for customers:** only releases, without `-SNAPSHOT`.
- **Changing it later:** if the next version turns out to be MINOR or MAJOR rather than PATCH, change the number at release time.

## Release procedure

1. **Tidy CHANGELOG.md:** rename the "Next version" section to the version being released and its date. Put any changed usage first.
2. **pom version:** remove `-SNAPSHOT` from `<version>` in `pom.xml`. Update the dependency version in `examples/` to match.
3. **Build and check:** pass the tests with `mvn clean package`, and check that `java -jar target/jdwgparser-X.Y.Z.jar --version` prints that version.
   - **Checksum:** create `jdwgparser-X.Y.Z.jar.sha256` in the `target` folder. Upload and keep this jar and the `.sha256` file together.
     ```bash
     cd target
     sha256sum jdwgparser-X.Y.Z.jar > jdwgparser-X.Y.Z.jar.sha256     # Linux, macOS, Git Bash
     ```
     ```powershell
     cd target                                                         # Windows PowerShell: the same format (lowercase hash, two spaces, file name)
     $f = 'jdwgparser-X.Y.Z.jar'; $h = (Get-FileHash $f -Algorithm SHA256).Hash.ToLower(); [IO.File]::WriteAllText("$PWD\$f.sha256", "$h  $f`n")
     ```
     Check the file with `sha256sum -c jdwgparser-X.Y.Z.jar.sha256` (Git Bash or similar). It should print `OK`.
4. **Commit and tag:** commit and add a `vX.Y.Z` tag (e.g. `git tag -a v0.1.0 -m "jDwgParser 0.1.0"`). A release's source is found by this tag.
5. **Publish and keep:** upload the jar and the `.sha256` to `vX.Y.Z` in GitHub Releases. Keep every jar given to customers, per version, to reproduce bug reports with the same jar.
6. **Next development version:** set the pom to the next `-SNAPSHOT` version and add an empty "Next version" section to the CHANGELOG.

## What to ask for in a bug report

1. **Version line:** the one line printed by `--version`. When a conversion fails, the command prints the same line.
2. **The command run:** the full command with its options; for the API, the calling code.
3. **Messages:** the `failed ...` line printed by the command, or the exception's stack trace.
4. **The drawing:** the file itself if possible. If it cannot be sent, the DWG version (e.g. AutoCAD 2018) and the file size.
5. **Expected and actual result:** if the image is wrong, what differs and how; if possible, an AutoCAD screenshot and the output PNG.

A report is reproduced with the source of the tag and the kept jar found from the version line. When a fixed version is released, the fix goes in the CHANGELOG.
