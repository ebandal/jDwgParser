package io.dwg.render;

import io.dwg.render.model.entity.Picture;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * Finds and reads the files of the IMAGEs. Only files inside the given folders are opened, whatever
 * path the drawing has: a drawing from somewhere else must not make this computer read other files
 * or connect to a server.
 */
final class PictureFiles {

    /** A larger picture is read with fewer pixels, or not at all. */
    private static final long MAX_PIXELS = 16_000_000L;
    private static final long MAX_FILE_PIXELS = 1_000_000_000L;

    /** A file that is a picture. */
    static final class Found {
        final Path file;
        final int width;
        final int height;

        Found(Path file, int width, int height) {
            this.file = file;
            this.width = width;
            this.height = height;
        }
    }

    private final List<Path> folders;
    private final Map<String, Found> found = new HashMap<>();                       // null when there is none
    private final Map<String, SoftReference<BufferedImage>> pictures = new HashMap<>();

    PictureFiles(List<Path> folders) {
        this.folders = new ArrayList<>(folders);
    }

    boolean isOf(List<Path> others) {
        return folders.equals(others);
    }

    /** The file of a path in a drawing, or null when it is not found or not a picture that can be read. */
    Found find(String path) {
        if (folders.isEmpty() || path.trim().isEmpty()) {
            return null;
        }
        if (!found.containsKey(path)) {
            Path file = file(path.trim().replace('\\', '/'));
            found.put(path, file == null ? null : size(file));
        }
        return found.get(path);
    }

    /** The path itself, seen from each folder, then its file name in each folder. */
    private Path file(String path) {
        for (Path folder : folders) {
            try {
                Path base = folder.toAbsolutePath().normalize();
                Path file = base.resolve(Paths.get(path)).normalize();
                if (file.startsWith(base) && Files.isRegularFile(file)
                        && file.toRealPath().startsWith(base.toRealPath())) {
                    return file;
                }
            } catch (InvalidPathException | IOException e) {
                // not a path here
            }
        }
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.isEmpty()) {
            return null;
        }
        for (Path folder : folders) {
            try (DirectoryStream<Path> s = Files.newDirectoryStream(folder)) {
                for (Path p : s) {
                    if (p.getFileName().toString().equalsIgnoreCase(name) && Files.isRegularFile(p)) {
                        return p;
                    }
                }
            } catch (IOException | java.nio.file.DirectoryIteratorException e) {
                // a folder that cannot be read has no pictures
            }
        }
        return null;
    }

    private interface Reading<T> {
        T from(ImageReader reader) throws IOException;
    }

    private static <T> T read(Path file, Reading<T> reading) {
        try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
            Iterator<ImageReader> readers = in == null ? null : ImageIO.getImageReaders(in);
            if (readers == null || !readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                return reading.from(reader);
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return null;                        // damaged, or of a kind that is not read
        }
    }

    private static Found size(Path file) {
        return read(file, r -> {
            int w = r.getWidth(0), h = r.getHeight(0);
            return w > 0 && h > 0 && (long) w * h <= MAX_FILE_PIXELS ? new Found(file, w, h) : null;
        });
    }

    /**
     * The picture with the settings of the entity.
     *
     * @param color that of the entity, for the dark pixels of a picture of two colors
     * @return null when the file cannot be read; it can have fewer pixels than the file
     */
    BufferedImage picture(Found f, Picture p, Color color, Color background) {
        String key = f.file + "|" + p.brightness + '|' + p.contrast + '|' + p.fade + '|' + p.transparent
                + '|' + color.getRGB() + '|' + background.getRGB();
        SoftReference<BufferedImage> kept = pictures.get(key);
        BufferedImage picture = kept == null ? null : kept.get();
        if (picture == null) {
            int step = (int) Math.ceil(Math.sqrt((double) f.width * f.height / MAX_PIXELS));
            BufferedImage source = read(f.file, r -> {
                ImageReadParam param = r.getDefaultReadParam();
                param.setSourceSubsampling(Math.max(step, 1), Math.max(step, 1), 0, 0);
                return r.read(0, param);
            });
            if (source == null) {
                return null;
            }
            picture = withSettings(source, p, color, background);
            pictures.put(key, new SoftReference<>(picture));
        }
        return picture;
    }

    static BufferedImage withSettings(BufferedImage source, Picture p, Color color, Color background) {
        int w = source.getWidth(), h = source.getHeight();
        ColorModel model = source.getColorModel();
        boolean twoColors = model.getPixelSize() == 1;
        int paper = p.transparent ? 0 : background.getRGB() | 0xFF000000;
        int[][] tables = { table(p, background.getRed()), table(p, background.getGreen()), table(p, background.getBlue()) };
        boolean gray = !(model instanceof IndexColorModel) && model.getNumColorComponents() == 1;
        Raster raster = source.getRaster();
        int shift = gray ? Math.max(0, model.getComponentSize(0) - 8) : 0;
        BufferedImage out = new BufferedImage(w, h, p.transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        int[] row = new int[w];
        for (int y = 0; y < h; y++) {
            source.getRGB(0, y, w, 1, row, 0, w);
            for (int x = 0; x < w; x++) {
                int c = row[x];
                if (twoColors) {                // the settings do not count for it (settled on the samples)
                    boolean dark = (c >> 16 & 255) + (c >> 8 & 255) + (c & 255) < 384;
                    row[x] = dark ? color.getRGB() | 0xFF000000 : paper;
                    continue;
                }
                if (gray) {                     // getRGB takes the values as linear light
                    int g = raster.getSample(x, y, 0) >> shift;
                    c = c & 0xFF000000 | g << 16 | g << 8 | g;
                }
                row[x] = c & 0xFF000000 | tables[0][c >> 16 & 255] << 16 | tables[1][c >> 8 & 255] << 8 | tables[2][c & 255];
            }
            out.setRGB(0, y, w, 1, row, 0, w);
        }
        return out;
    }

    /**
     * What becomes of a color value 0 to 255: brightness, then contrast, then faded into the background
     * (settled on the samples). 50 is the neutral brightness and contrast.
     */
    static int[] table(Picture p, int background) {
        double brightness = exponent(p.brightness), contrast = exponent(p.contrast);
        double fade = Math.max(0, Math.min(100, p.fade)) / 100.0;
        int[] table = new int[256];
        for (int i = 0; i < 256; i++) {
            double t = brightness == 0.0 ? 1.0 : brightness == Double.POSITIVE_INFINITY ? 0.0 : Math.pow(i / 255.0, brightness);
            double side = Math.abs(2.0 * t - 1.0);      // the distance from the middle, 0 to 1
            side = contrast == 0.0 ? 1.0 : contrast == Double.POSITIVE_INFINITY ? 0.0 : Math.pow(side, contrast);
            t = t < 0.5 ? (1.0 - side) / 2.0 : (1.0 + side) / 2.0;
            table[i] = (int) Math.round(255.0 * t * (1.0 - fade) + background * fade);
        }
        return table;
    }

    /** 1 for 50, without end towards 0, and 0 for 100. */
    private static double exponent(int setting) {
        double s = Math.max(0, Math.min(100, setting)) / 100.0;
        return s == 0.0 ? Double.POSITIVE_INFINITY : s == 1.0 ? 0.0 : Math.log(0.5) / Math.log(1.0 - s);
    }

    /** The picture with each {@code n} x {@code n} pixels averaged into one. */
    static BufferedImage reduced(BufferedImage source, int n) {
        int w = (source.getWidth() + n - 1) / n, h = (source.getHeight() + n - 1) / n;
        BufferedImage out = new BufferedImage(w, h, source.getType());
        int[] rows = new int[source.getWidth() * n];
        for (int y = 0; y < h; y++) {
            int high = Math.min(n, source.getHeight() - y * n);
            source.getRGB(0, y * n, source.getWidth(), high, rows, 0, source.getWidth());
            for (int x = 0; x < w; x++) {
                int wide = Math.min(n, source.getWidth() - x * n);
                long a = 0, r = 0, g = 0, b = 0;
                for (int j = 0; j < high; j++) {
                    for (int i = 0; i < wide; i++) {
                        int c = rows[j * source.getWidth() + x * n + i], alpha = c >>> 24;
                        a += alpha;
                        r += alpha * (c >> 16 & 255);
                        g += alpha * (c >> 8 & 255);
                        b += alpha * (c & 255);
                    }
                }
                if (a > 0) {
                    out.setRGB(x, y, (int) ((a + wide * high / 2) / (wide * high)) << 24 | (int) ((r + a / 2) / a) << 16
                            | (int) ((g + a / 2) / a) << 8 | (int) ((b + a / 2) / a));
                }
            }
        }
        return out;
    }

    /** The picture with {@code n} x {@code n} pixels for each. */
    static BufferedImage enlarged(BufferedImage source, int n) {
        int w = source.getWidth(), h = source.getHeight();
        BufferedImage out = new BufferedImage(n * w, n * h, source.getType());
        int[] row = new int[w], wide = new int[n * w];
        for (int y = 0; y < n * h; y++) {
            if (y % n == 0) {
                source.getRGB(0, y / n, w, 1, row, 0, w);
                for (int x = 0; x < n * w; x++) {
                    wide[x] = row[x / n];
                }
            }
            out.setRGB(0, y, n * w, 1, wide, 0, n * w);
        }
        return out;
    }
}
