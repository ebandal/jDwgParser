package io.dwg.render;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.dwg.render.model.TextStyle;

/**
 * Finds the fonts of text styles: shape fonts in folders, by the file name without its folder and case;
 * TrueType fonts in the same folders, then among those installed.
 */
final class FontFolders {

    /** What stands for a shape font that is not found, when the folders have it. */
    private static final String SUBSTITUTE = "simplex.shx";
    /** The font of the letters that a TrueType font lacks. */
    private static final String HANGUL = "Gulim";
    private TextFont others;
    private static final long MAX_FILE = 64L << 20;

    private final Map<String, Path> files = new HashMap<>();
    private final Map<String, ShxFont> fonts = new HashMap<>();
    private final List<Path> folders;
    private final boolean installed;
    private final TrueTypeFonts own;
    private final Map<String, TextFont> trueTypes = new HashMap<>();

    FontFolders(List<Path> folders) {
        this(folders, false);
    }

    /** @param installed whether to use the TrueType fonts installed on this computer */
    FontFolders(List<Path> folders, boolean installed) {
        this.installed = installed;
        this.own = new TrueTypeFonts(folders, 1);
        this.folders = new ArrayList<>(folders);
        for (Path folder : folders) {
            try (DirectoryStream<Path> s = Files.newDirectoryStream(folder)) {
                for (Path p : s) {
                    String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.endsWith(".shx")) {
                        files.putIfAbsent(name, p);         // the first folder goes first
                    }
                }
            } catch (IOException | java.nio.file.DirectoryIteratorException e) {
                // a folder that cannot be read has no fonts
            }
        }
    }

    boolean isOf(List<Path> others, boolean installed) {
        return this.installed == installed && folders.equals(others);
    }

    /** The font of a style; {@link TextFont#SYSTEM} if it is not found and nothing else stands for it. */
    TextFont font(TextStyle style, Charset ofDrawing) {
        if (style == null) {
            return TextFont.SYSTEM;
        }
        boolean shape = style.fontFile.toLowerCase(Locale.ROOT).trim().endsWith(".shx");
        if (!shape && !style.fontFamily.isEmpty()) {
            return trueType(style.fontFamily, style.fontFile, style.bold, style.italic);
        }
        if (style.fontFile.trim().isEmpty()) {
            return font(SUBSTITUTE, style.bigFontFile, ofDrawing);     // a style without a font
        }
        if (shxName(style.fontFile) == null) {
            return trueType("", style.fontFile, false, false);
        }
        return font(style.fontFile, style.bigFontFile, ofDrawing);
    }

    /**
     * A TrueType font by its family, or by its file when the family is not found or not given.
     * Without both, the system font in this style.
     */
    TextFont trueType(String family, String file, boolean bold, boolean italic) {
        return trueTypes.computeIfAbsent(family + '|' + file + '|' + bold + '|' + italic, k -> {
            TrueTypeFonts there = installed ? TrueTypeFonts.installed() : null;
            TextFont f = trueType(own.byFamily(family, bold, italic), bold, italic);
            if (f == null && there != null) {
                f = trueType(there.byFamily(family, bold, italic), bold, italic);
            }
            if (f == null) {
                TrueTypeFonts.Face face = own.byFile(file);
                face = face == null && there != null ? there.byFile(file) : face;
                // a file is a font of one style: that is not changed
                f = face == null ? null : trueType(face, face.bold, face.italic);
            }
            return f == null ? TextFont.system(bold, italic) : f;
        });
    }

    private TextFont trueType(TrueTypeFonts.Face face, boolean bold, boolean italic) {
        java.awt.Font font = face == null ? null : face.font();
        if (font == null) {
            return null;
        }
        int missing = (bold && !face.bold ? java.awt.Font.BOLD : 0) | (italic && !face.italic ? java.awt.Font.ITALIC : 0);
        return new TextFont.TrueType(missing == 0 ? font : font.deriveFont(missing), face.averageWidth, letters());
    }

    /** The letters a TrueType font does not have. */
    private TextFont letters() {
        if (others == null) {
            TrueTypeFonts.Face hangul = own.byFamily(HANGUL, false, false);
            if (hangul == null && installed) {
                hangul = TrueTypeFonts.installed().byFamily(HANGUL, false, false);
            }
            java.awt.Font font = hangul == null ? null : hangul.font();
            others = font == null ? TextFont.SYSTEM : new TextFont.TrueType(font, hangul.averageWidth, TextFont.SYSTEM);
        }
        return others;
    }

    TextFont font(String file, String bigFile, Charset ofDrawing) {
        String name = shxName(file);
        if (name == null || files.isEmpty()) {
            return TextFont.SYSTEM;
        }
        ShxFont font = load(name);
        if (font == null || !font.isFont() || font.isBig()) {
            font = load(SUBSTITUTE);
        }
        if (font == null || !font.isFont()) {
            return TextFont.SYSTEM;
        }
        String bigName = shxName(bigFile);
        ShxFont big = bigName == null ? null : load(bigName);
        if (big != null && !(big.isBig() && big.isFont())) {
            big = null;
        }
        return new TextFont.Shx(font, big, big == null ? ofDrawing
                : TextFont.bigFontCharset(bigName.substring(0, bigName.length() - 4), ofDrawing));
    }

    /** The shapes of a style that stands for a shape file, or null when the file is not found. */
    ShxFont shapes(TextStyle style) {
        String name = style == null ? null : shxName(style.fontFile);
        return name == null ? null : load(name);
    }

    /** The name of a shape font file in lower case, with its extension; null for another kind of font. */
    static String shxName(String file) {
        if (file == null) {
            return null;
        }
        String name = file.substring(Math.max(file.lastIndexOf('/'), file.lastIndexOf('\\')) + 1).trim()
                .toLowerCase(Locale.ROOT);
        if (name.isEmpty() || name.matches(".*\\.(ttf|ttc|otf|pfb)")) {
            return null;
        }
        return name.endsWith(".shx") ? name : name + ".shx";
    }

    private ShxFont load(String name) {
        if (!fonts.containsKey(name)) {
            ShxFont font = null;
            Path p = files.get(name);
            try {
                if (p != null && Files.size(p) <= MAX_FILE) {
                    font = ShxFont.read(Files.readAllBytes(p));
                }
            } catch (IOException e) {
                // a damaged font is as one not found
            }
            fonts.put(name, font);
        }
        return fonts.get(name);
    }
}
