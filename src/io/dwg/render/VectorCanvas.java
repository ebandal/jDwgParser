package io.dwg.render;

import java.awt.Color;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.zip.Deflater;

/**
 * Vector outputs of the {@link Renderer}: SVG and PDF. Both get the shapes in output coordinates
 * (y down, as in the PNG output) and write them as paths; lines are one unit wide unless told
 * otherwise, with round caps and joins.
 */
final class VectorCanvas {

    private VectorCanvas() {
    }

    /** The factor by which a picture has more pixels than are of use: 4 per output unit are kept. */
    private static int excess(AffineTransform toOutput) {
        return (int) Math.max(1.0, Math.min(1.0 / Renderer.pixelSize(toOutput) / 4.0, 1 << 15));
    }

    /** A number with at most 3 decimals and no trailing zeros. */
    static String num(double v) {
        if (Math.abs(v) < 0.0005) {
            return "0";
        }
        String s = String.format(Locale.ROOT, "%.3f", v);
        int end = s.length();
        while (s.charAt(end - 1) == '0') end--;
        if (s.charAt(end - 1) == '.') end--;
        return s.substring(0, end);
    }

    /** SVG 1.1. */
    static final class Svg implements Renderer.Canvas {
        private final StringBuilder out = new StringBuilder();
        private int clips;
        private final Map<BufferedImage, String> pictures = new IdentityHashMap<>();

        Svg(int width, int height, Color background) {
            out.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n");
            out.append("<svg xmlns=\"http://www.w3.org/2000/svg\" xmlns:xlink=\"http://www.w3.org/1999/xlink\" version=\"1.1\" width=\"").append(width)
               .append("\" height=\"").append(height).append("\" viewBox=\"0 0 ").append(width).append(' ')
               .append(height).append("\">\n");
            out.append("<rect width=\"100%\" height=\"100%\" fill=\"").append(hex(background)).append("\"/>\n");
            out.append("<g stroke-width=\"1\" stroke-linecap=\"round\" stroke-linejoin=\"round\">\n");
        }

        @Override
        public void fill(Shape s, Color c) {
            String d = pathData(s);
            if (d.isEmpty()) return;
            out.append("<path d=\"").append(d).append("\" fill=\"").append(hex(c)).append('"');
            if (c.getAlpha() < 255) {
                out.append(" fill-opacity=\"").append(num(c.getAlpha() / 255.0)).append('"');
            }
            if (s.getPathIterator(null).getWindingRule() == PathIterator.WIND_EVEN_ODD) {
                out.append(" fill-rule=\"evenodd\"");
            }
            out.append(" stroke=\"none\"/>\n");
        }

        @Override
        public void draw(Shape s, Color c, float width) {
            draw(s, c, width, null);
        }

        private void draw(Shape s, Color c, float width, String clip) {
            String d = pathData(s);
            if (d.isEmpty()) return;
            out.append("<path d=\"").append(d).append("\" fill=\"none\" stroke=\"").append(hex(c)).append('"');
            if (c.getAlpha() < 255) {
                out.append(" stroke-opacity=\"").append(num(c.getAlpha() / 255.0)).append('"');
            }
            if (width != 1f) {
                out.append(" stroke-width=\"").append(num(width)).append('"');
            }
            if (clip != null) {
                out.append(" clip-path=\"url(#").append(clip).append(")\"");
            }
            out.append("/>\n");
        }

        @Override
        public void drawClipped(Shape lines, Shape clip, Color c, float width) {
            draw(lines, c, width, clipPath(clip));
        }

        @Override
        public void clip(Shape area) {
            String id = clipPath(area);             // it is written before the group
            out.append("<g clip-path=\"url(#").append(id).append(")\">\n");
        }

        @Override
        public void unclip() {
            out.append("</g>\n");
        }

        /** The picture is in the file once, as PNG data. */
        @Override
        public void picture(BufferedImage picture, AffineTransform t) {
            String id = pictures.get(picture);
            if (id == null) {
                int n = excess(t);
                ByteArrayOutputStream png = new ByteArrayOutputStream();
                try {
                    javax.imageio.ImageIO.write(n == 1 ? picture : PictureFiles.reduced(picture, n), "png", png);
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
                id = "p" + (pictures.size() + 1);
                pictures.put(picture, id);
                out.append("<defs><image id=\"").append(id).append("\" width=\"").append(picture.getWidth())
                   .append("\" height=\"").append(picture.getHeight())
                   .append("\" preserveAspectRatio=\"none\" xlink:href=\"data:image/png;base64,")
                   .append(java.util.Base64.getEncoder().encodeToString(png.toByteArray())).append("\"/></defs>\n");
            }
            out.append("<use xlink:href=\"#").append(id).append("\" transform=\"matrix(");
            double[] m = new double[6];
            t.getMatrix(m);
            for (int i = 0; i < 6; i++) {
                out.append(i == 0 ? "" : " ").append(i < 4 ? String.format(Locale.ROOT, "%.9g", m[i]) : num(m[i]));
            }
            out.append(")\"/>\n");
        }

        /** Defines a clip path and gives its id. */
        private String clipPath(Shape clip) {
            String id = "c" + (++clips);
            out.append("<clipPath id=\"").append(id).append("\"><path d=\"").append(pathData(clip)).append('"');
            if (clip.getPathIterator(null).getWindingRule() == PathIterator.WIND_EVEN_ODD) {
                out.append(" clip-rule=\"evenodd\"");
            }
            out.append("/></clipPath>\n");
            return id;
        }

        String finish() {
            out.append("</g>\n</svg>\n");
            return out.toString();
        }

        private static String hex(Color c) {
            return String.format("#%02x%02x%02x", c.getRed(), c.getGreen(), c.getBlue());
        }

        private static String pathData(Shape s) {
            StringBuilder d = new StringBuilder();
            double[] p = new double[6];
            for (PathIterator it = s.getPathIterator(null); !it.isDone(); it.next()) {
                switch (it.currentSegment(p)) {
                    case PathIterator.SEG_MOVETO:
                        d.append('M').append(num(p[0])).append(' ').append(num(p[1]));
                        break;
                    case PathIterator.SEG_LINETO:
                        d.append('L').append(num(p[0])).append(' ').append(num(p[1]));
                        break;
                    case PathIterator.SEG_QUADTO:
                        d.append('Q').append(num(p[0])).append(' ').append(num(p[1])).append(' ')
                         .append(num(p[2])).append(' ').append(num(p[3]));
                        break;
                    case PathIterator.SEG_CUBICTO:
                        d.append('C').append(num(p[0])).append(' ').append(num(p[1])).append(' ')
                         .append(num(p[2])).append(' ').append(num(p[3])).append(' ')
                         .append(num(p[4])).append(' ').append(num(p[5]));
                        break;
                    default:
                        d.append('Z');
                        break;
                }
            }
            return d.toString();
        }
    }

    /**
     * PDF 1.4, one page: a catalog, the page tree, the page, its content stream (Flate) and the
     * cross-reference table. Translucent fills use an ExtGState per opacity.
     */
    static final class Pdf implements Renderer.Canvas {
        private final StringBuilder content = new StringBuilder();
        private final int width;
        private final int height;
        private float lineWidth = 1f;       // the one set in the content
        private final java.util.List<Float> outerWidths = new java.util.ArrayList<>();
        private final Map<Integer, String> opacities = new LinkedHashMap<>();
        private final Map<BufferedImage, Integer> pictures = new IdentityHashMap<>();
        private final java.util.List<byte[]> pictureObjects = new java.util.ArrayList<>();      // from object 5 on

        Pdf(int width, int height, Color background) {
            this.width = width;
            this.height = height;
            content.append("1 w 1 J 1 j\n");
            color(background, "rg");
            content.append("0 0 ").append(width).append(' ').append(height).append(" re f\n");
        }

        @Override
        public void fill(Shape s, Color c) {
            content.append("q\n");
            alpha(c);
            color(c, "rg");
            path(s);
            content.append(evenOdd(s) ? "f*\n" : "f\n");
            content.append("Q\n");
        }

        @Override
        public void draw(Shape s, Color c, float width) {
            color(c, "RG");
            if (width != this.lineWidth) {
                this.lineWidth = width;
                content.append(num(width)).append(" w\n");
            }
            path(s);
            content.append("S\n");
        }

        @Override
        public void drawClipped(Shape lines, Shape clip, Color c, float width) {
            content.append("q\n");
            path(clip);
            content.append(evenOdd(clip) ? "W* n\n" : "W n\n");
            float outside = lineWidth;
            draw(lines, c, width);
            lineWidth = outside;                // Q brings the width back
            content.append("Q\n");
        }

        @Override
        public void clip(Shape area) {
            content.append("q\n");
            path(area);
            content.append(evenOdd(area) ? "W* n\n" : "W n\n");
            outerWidths.add(lineWidth);
        }

        @Override
        public void unclip() {
            content.append("Q\n");
            lineWidth = outerWidths.remove(outerWidths.size() - 1);
        }

        /** The picture is in the file once: its colors, and its opacities as an SMask. */
        @Override
        public void picture(BufferedImage picture, AffineTransform t) {
            Integer number = pictures.get(picture);
            if (number == null) {
                int n = excess(t);
                BufferedImage p = n == 1 ? picture : PictureFiles.reduced(picture, n);
                int w = p.getWidth(), h = p.getHeight();
                byte[] rgb = new byte[3 * w * h], alpha = p.getColorModel().hasAlpha() ? new byte[w * h] : null;
                int[] row = new int[w];
                for (int y = 0, i = 0; y < h; y++) {
                    p.getRGB(0, y, w, 1, row, 0, w);
                    for (int x = 0; x < w; x++, i++) {
                        rgb[3 * i] = (byte) (row[x] >> 16);
                        rgb[3 * i + 1] = (byte) (row[x] >> 8);
                        rgb[3 * i + 2] = (byte) row[x];
                        if (alpha != null) {
                            alpha[i] = (byte) (row[x] >> 24);
                        }
                    }
                }
                String mask = "";
                if (alpha != null) {
                    pictureObject(w, h, "/DeviceGray", "", alpha);
                    mask = " /SMask " + (4 + pictureObjects.size()) + " 0 R";
                }
                pictureObject(w, h, "/DeviceRGB", mask, rgb);
                number = 4 + pictureObjects.size();
                pictures.put(picture, number);
            }
            // a picture fills the unit square, y up
            AffineTransform m = new AffineTransform(1, 0, 0, -1, 0, height);
            m.concatenate(t);
            m.concatenate(new AffineTransform(picture.getWidth(), 0, 0, -picture.getHeight(), 0, picture.getHeight()));
            content.append("q ").append(num(m.getScaleX())).append(' ').append(num(m.getShearY())).append(' ')
                   .append(num(m.getShearX())).append(' ').append(num(m.getScaleY())).append(' ')
                   .append(num(m.getTranslateX())).append(' ').append(num(m.getTranslateY())).append(" cm /Im")
                   .append(number).append(" Do Q\n");
        }

        private void pictureObject(int w, int h, String colors, String more, byte[] data) {
            byte[] stream = deflate(data);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            write(out, "<< /Type /XObject /Subtype /Image /Width " + w + " /Height " + h + " /ColorSpace " + colors
                    + " /BitsPerComponent 8" + more + " /Filter /FlateDecode /Length " + stream.length + " >>\nstream\n");
            out.write(stream, 0, stream.length);
            write(out, "\nendstream");
            pictureObjects.add(out.toByteArray());
        }

        private static byte[] deflate(byte[] raw) {
            Deflater deflater = new Deflater();
            deflater.setInput(raw);
            deflater.finish();
            ByteArrayOutputStream packed = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            while (!deflater.finished()) {
                packed.write(buf, 0, deflater.deflate(buf));
            }
            deflater.end();
            return packed.toByteArray();
        }

        private void alpha(Color c) {
            if (c.getAlpha() < 255) {
                String name = opacities.computeIfAbsent(c.getAlpha(), a -> "GS" + (opacities.size() + 1));
                content.append('/').append(name).append(" gs\n");
            }
        }

        private void color(Color c, String op) {
            content.append(num(c.getRed() / 255.0)).append(' ').append(num(c.getGreen() / 255.0)).append(' ')
                   .append(num(c.getBlue() / 255.0)).append(' ').append(op).append('\n');
        }

        private static boolean evenOdd(Shape s) {
            return s.getPathIterator(null).getWindingRule() == PathIterator.WIND_EVEN_ODD;
        }

        /** The path in PDF coordinates (y up); quadratic segments become cubic ones. */
        private void path(Shape s) {
            double[] p = new double[6];
            double x = 0, y = 0;
            for (PathIterator it = s.getPathIterator(null); !it.isDone(); it.next()) {
                switch (it.currentSegment(p)) {
                    case PathIterator.SEG_MOVETO:
                        point(p[0], p[1]).append("m\n");
                        x = p[0];
                        y = p[1];
                        break;
                    case PathIterator.SEG_LINETO:
                        point(p[0], p[1]).append("l\n");
                        x = p[0];
                        y = p[1];
                        break;
                    case PathIterator.SEG_QUADTO: {
                        double c1x = x + 2.0 / 3.0 * (p[0] - x), c1y = y + 2.0 / 3.0 * (p[1] - y);
                        double c2x = p[2] + 2.0 / 3.0 * (p[0] - p[2]), c2y = p[3] + 2.0 / 3.0 * (p[1] - p[3]);
                        point(c1x, c1y);
                        point(c2x, c2y);
                        point(p[2], p[3]).append("c\n");
                        x = p[2];
                        y = p[3];
                        break;
                    }
                    case PathIterator.SEG_CUBICTO:
                        point(p[0], p[1]);
                        point(p[2], p[3]);
                        point(p[4], p[5]).append("c\n");
                        x = p[4];
                        y = p[5];
                        break;
                    default:
                        content.append("h\n");
                        break;
                }
            }
        }

        private StringBuilder point(double px, double py) {
            return content.append(num(px)).append(' ').append(num(height - py)).append(' ');
        }

        byte[] finish() {
            byte[] stream = deflate(content.toString().getBytes(StandardCharsets.US_ASCII));

            StringBuilder gs = new StringBuilder();
            opacities.forEach((a, name) -> gs.append('/').append(name).append(" << /Type /ExtGState /ca ")
                    .append(num(a / 255.0)).append(" >> "));

            StringBuilder xobjects = new StringBuilder();
            pictures.values().stream().sorted().forEach(n -> xobjects.append("/Im").append(n).append(' ').append(n)
                    .append(" 0 R "));

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            int objects = 4 + pictureObjects.size();
            long[] offsets = new long[objects + 1];
            write(out, "%PDF-1.4\n%âãÏÓ\n");
            offsets[1] = out.size();
            write(out, "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
            offsets[2] = out.size();
            write(out, "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
            offsets[3] = out.size();
            write(out, "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 " + width + " " + height + "]"
                    + " /Resources << /ExtGState << " + gs + ">>"
                    + (xobjects.length() == 0 ? "" : " /XObject << " + xobjects + ">>") + " >> /Contents 4 0 R >>\nendobj\n");
            offsets[4] = out.size();
            write(out, "4 0 obj\n<< /Length " + stream.length + " /Filter /FlateDecode >>\nstream\n");
            out.write(stream, 0, stream.length);
            write(out, "\nendstream\nendobj\n");
            for (int i = 5; i <= objects; i++) {
                offsets[i] = out.size();
                write(out, i + " 0 obj\n");
                byte[] picture = pictureObjects.get(i - 5);
                out.write(picture, 0, picture.length);
                write(out, "\nendobj\n");
            }
            long xref = out.size();
            StringBuilder table = new StringBuilder("xref\n0 " + (objects + 1) + "\n0000000000 65535 f \n");
            for (int i = 1; i <= objects; i++) {
                table.append(String.format("%010d 00000 n \n", offsets[i]));
            }
            table.append("trailer\n<< /Size ").append(objects + 1).append(" /Root 1 0 R >>\nstartxref\n").append(xref).append("\n%%EOF\n");
            write(out, table.toString());
            return out.toByteArray();
        }

        private static void write(ByteArrayOutputStream out, String s) {
            byte[] b = s.getBytes(StandardCharsets.ISO_8859_1);
            out.write(b, 0, b.length);
        }
    }
}
