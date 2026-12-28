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

/** Finds the shape fonts of text styles in folders, by the file name without its folder and case. */
final class FontFolders {

    /** What stands for a shape font that is not found, when the folders have it. */
    private static final String SUBSTITUTE = "simplex.shx";
    private static final long MAX_FILE = 64L << 20;

    private final Map<String, Path> files = new HashMap<>();
    private final Map<String, ShxFont> fonts = new HashMap<>();
    private final List<Path> folders;

    FontFolders(List<Path> folders) {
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

    boolean isOf(List<Path> others) {
        return folders.equals(others);
    }

    /** The font of a style, {@link TextFont#SYSTEM} for a TrueType font or without any shape font found. */
    TextFont font(TextStyle style, Charset ofDrawing) {
        return style == null || files.isEmpty() ? TextFont.SYSTEM : font(style.fontFile, style.bigFontFile, ofDrawing);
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
