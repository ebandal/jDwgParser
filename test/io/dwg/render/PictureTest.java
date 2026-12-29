package io.dwg.render;

import io.dwg.core.type.DwgHandleRef;
import io.dwg.core.type.Point3D;
import io.dwg.entities.AbstractDwgEntity;
import io.dwg.entities.DwgObject;
import io.dwg.entities.concrete.DwgGenericObject;
import io.dwg.entities.concrete.DwgImage;
import io.dwg.entities.concrete.DwgLine;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.entity.Picture;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pictures of IMAGE entities, with small files made here. */
class PictureTest {
    @TempDir
    Path dir;
    private Path folder;

    /** 4 x 2 pixels: red red green green, blue blue white white. */
    @BeforeEach
    void files() throws IOException {
        folder = Files.createDirectories(dir.resolve("drawing"));
        ImageIO.write(four(), "png", folder.resolve("Four.png").toFile());
    }

    private static BufferedImage four() {
        BufferedImage i = new BufferedImage(4, 2, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 4; x++) {
            i.setRGB(x, 0, x < 2 ? 0xFF0000 : 0x00FF00);
            i.setRGB(x, 1, x < 2 ? 0x0000FF : 0xFFFFFF);
        }
        return i;
    }

    @Test
    void picturePixelsAreInTheirPlace() {
        BufferedImage p = render(build(image(7), definition("C:\\else\\where\\four.PNG")));
        assertColor(0xFF0000, p, 5, 15);
        assertColor(0x00FF00, p, 35, 15);
        assertColor(0x0000FF, p, 5, 5);
        assertColor(0xFFFFFF, p, 35, 5);
        assertColor(0x000000, p, 45, 5);
    }

    @Test
    void picturesOffOrTurnedAreOnlyTheirFrame() {
        assertColor(0, render(build(image(6), definition("four.png"))), 5, 15);
        DwgImage turned = image(5);
        turned.setUVector(new double[] {8, 6, 0});
        turned.setVVector(new double[] {-6, 8, 0});
        assertColor(0, render(build(turned, definition("four.png"))), 5, 15);
        turned.setValue("DISPLAYPROPS", 7);
        assertColor(0xFF0000, render(build(turned, definition("four.png"))), 4, 18);
        DwgGenericObject unloaded = definition("four.png");
        unloaded.setValue("ISLOADED", false);
        assertColor(0, render(build(image(7), unloaded)), 5, 15);
    }

    @Test
    void clipBoundaryCutsThePicture() {
        DwgImage i = image(7);
        i.setClippingState(1);
        i.setValue("CLIPBOUNDARY", new ArrayList<Object>(Arrays.asList(Point3D.of(-0.5, -0.5, 0), Point3D.of(1.5, 0.5, 0))));
        BufferedImage p = render(build(i, definition("four.png")));
        assertColor(0xFF0000, p, 5, 15);
        assertColor(0, p, 35, 15);
        i.setValue("CLIPMODE", true);
        p = render(build(i, definition("four.png")));
        assertColor(0, p, 5, 15);
        assertColor(0x00FF00, p, 35, 15);
        i.setValue("DISPLAYPROPS", 3);                  // the boundary is not used
        assertColor(0xFF0000, render(build(i, definition("four.png"))), 5, 15);
    }

    @Test
    void onlyFilesInsideTheFoldersAreOpened() throws IOException {
        ImageIO.write(four(), "png", dir.resolve("outside.png").toFile());
        Files.createDirectories(folder.resolve("sub"));
        ImageIO.write(four(), "png", folder.resolve("sub/inner.png").toFile());
        Files.write(folder.resolve("text.png"), "not a picture".getBytes(StandardCharsets.US_ASCII));
        PictureFiles f = new PictureFiles(java.util.Collections.singletonList(folder));
        assertNotNull(f.find("four.png"));
        assertNotNull(f.find("sub\\inner.png"));
        assertNotNull(f.find(".\\sub\\..\\sub\\inner.png"));
        assertNotNull(f.find("\\\\server\\share\\four.png"), "by its name alone");
        assertNull(f.find("..\\outside.png"));
        assertNull(f.find(dir.resolve("outside.png").toAbsolutePath().toString()));
        assertNull(f.find("inner.png"));
        assertNull(f.find("text.png"));
        assertNull(f.find("a\0b:*?.png"));
        assertNull(f.find(".."));
        assertNull(new PictureFiles(new ArrayList<>()).find("four.png"));
    }

    /** The values measured on drawings with each setting. */
    @Test
    void brightnessContrastAndFade() {
        assertTable(50, 50, 0, 128, 128, 200, 200);
        assertTable(25, 50, 0, 128, 48, 200, 142);
        assertTable(75, 50, 0, 128, 181, 200, 226);
        assertTable(50, 25, 0, 32, 64, 200, 160);
        assertTable(50, 75, 0, 32, 17, 200, 224);
        assertTable(50, 50, 25, 32, 88, 200, 214);
        assertTable(70, 70, 20, 56, 117, 200, 239);
        assertTable(0, 50, 0, 8, 0, 248, 0);
        assertTable(100, 50, 0, 8, 255, 248, 255);
        assertTable(50, 0, 0, 8, 128, 248, 128);
        assertTable(50, 100, 0, 104, 0, 128, 255);
    }

    private static void assertTable(int brightness, int contrast, int fade, int... values) {
        Picture p = new Picture();
        p.brightness = brightness;
        p.contrast = contrast;
        p.fade = fade;
        int[] table = PictureFiles.table(p, 255);
        for (int i = 0; i < values.length; i += 2) {
            assertEquals(values[i + 1], table[values[i]], 1, brightness + " " + contrast + " " + fade + " of " + values[i]);
        }
    }

    @Test
    void twoColorPicturesHaveTheColorOfTheEntity() {
        BufferedImage bits = new BufferedImage(2, 1, BufferedImage.TYPE_BYTE_BINARY);
        bits.setRGB(1, 0, 0xFFFFFF);
        Picture p = new Picture();
        p.fade = 50;
        BufferedImage o = PictureFiles.withSettings(bits, p, Color.RED, Color.DARK_GRAY);
        assertEquals(0xFFFF0000, o.getRGB(0, 0));
        assertEquals(Color.DARK_GRAY.getRGB(), o.getRGB(1, 0));
        p.transparent = true;
        assertEquals(0, PictureFiles.withSettings(bits, p, Color.RED, Color.DARK_GRAY).getRGB(1, 0) >>> 24);
    }

    @Test
    void grayValuesStayAndOpacityCountsWhenAskedFor() {
        BufferedImage gray = new BufferedImage(1, 1, BufferedImage.TYPE_BYTE_GRAY);
        gray.getRaster().setSample(0, 0, 0, 100);
        assertEquals(0xFF646464, PictureFiles.withSettings(gray, new Picture(), Color.RED, Color.BLACK).getRGB(0, 0));
        BufferedImage half = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        half.setRGB(0, 0, 0x80102030);
        Picture p = new Picture();
        assertEquals(0xFF102030, PictureFiles.withSettings(half, p, Color.RED, Color.BLACK).getRGB(0, 0));
        p.transparent = true;
        assertEquals(0x80102030, PictureFiles.withSettings(half, p, Color.RED, Color.BLACK).getRGB(0, 0));
    }

    @Test
    void largePicturesAreAveraged() {
        BufferedImage i = PictureFiles.reduced(four(), 2);
        assertEquals(2, i.getWidth());
        assertEquals(0xFF800080, i.getRGB(0, 0));
        assertEquals(0xFF80FF80, i.getRGB(1, 0));
        assertEquals(1, PictureFiles.reduced(four(), 100).getWidth());
    }

    @Test
    void framesCanBeOff() {
        DwgGenericObject v = generic(0x91, "RASTERVARIABLES");
        Drawing d = build(image(7), definition("four.png"), v);
        assertTrue(((Picture) d.modelSpace.get(1)).frame);
        for (int frame : new int[] {0, 3}) {
            v.setValue("DISPLAYFRAME", frame);
            assertFalse(((Picture) build(image(7), definition("four.png"), v).modelSpace.get(1)).frame);
        }
    }

    @Test
    void vectorOutputsHoldThePictureOnce() {
        DwgImage second = image(7);
        second.setHandle(0x49);
        second.setInsertionPoint(Point3D.of(50, 0, 0));
        Drawing d = build(image(7), second, definition("four.png"));
        String svg = renderer().renderSvg(d);
        assertEquals(2, svg.split("<image ").length);
        assertEquals(3, svg.split("<use ").length);
        String pdf = new String(renderer().renderPdf(d), StandardCharsets.ISO_8859_1);
        assertEquals(2, pdf.split("/Subtype /Image").length);
        // each entry of the cross-reference table is where its object starts
        Matcher m = Pattern.compile("(\\d{10}) 00000 n").matcher(pdf);
        int n = 0;
        while (m.find()) {
            assertTrue(pdf.startsWith(++n + " 0 obj", Integer.parseInt(m.group(1))), "object " + n);
        }
        assertEquals(5, n);
    }

    @Test
    void svgWithAClippedPictureIsWellFormed() throws Exception {
        DwgImage i = image(15);
        i.setClippingState(1);
        i.setValue("CLIPBOUNDARY", new ArrayList<Object>(Arrays.asList(Point3D.of(-0.5, -0.5, 0), Point3D.of(1.5, 0.5, 0))));
        String svg = renderer().renderSvg(build(i, definition("four.png")));
        org.w3c.dom.Document d = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
        org.w3c.dom.Element use = (org.w3c.dom.Element) d.getElementsByTagName("use").item(0);
        String clip = ((org.w3c.dom.Element) d.getElementsByTagName("clipPath").item(0)).getAttribute("id");
        assertEquals("url(#" + clip + ")", ((org.w3c.dom.Element) use.getParentNode()).getAttribute("clip-path"));
    }

    /** Pixels of 10 units from (0, 0) on. */
    private static DwgImage image(int display) {
        DwgImage i = inModelSpace(new DwgImage(), 0x48);
        i.setInsertionPoint(Point3D.of(0, 0, 0));
        i.setUVector(new double[] {10, 0, 0});
        i.setVVector(new double[] {0, 10, 0});
        i.setWidth(4);
        i.setHeight(2);
        i.setValue("DISPLAYPROPS", display);
        i.setValue("IMAGEDEF", DwgHandleRef.of(0x90));
        return i;
    }

    private static DwgGenericObject definition(String path) {
        DwgGenericObject c = generic(0x90, "IMAGEDEF");
        c.setValue("FILEPATH", path);
        c.setValue("ISLOADED", true);
        return c;
    }

    private static DwgGenericObject generic(long handle, String name) {
        DwgGenericObject c = new DwgGenericObject(io.dwg.entities.DwgObjectType.UNKNOWN);
        c.setHandle(handle);
        c.setClassName(name);
        return c;
    }

    private static <T extends AbstractDwgEntity> T inModelSpace(T e, long handle) {
        e.setHandle(handle);
        e.setLayerHandle(DwgHandleRef.of(0x10));
        e.setEntityMode(2);
        return e;
    }

    private static Drawing build(DwgObject... objects) {
        DocumentDrawing.Builder b = new DocumentDrawing.Builder();
        DwgLine size = inModelSpace(new DwgLine(), 0x1F);       // makes the picture reach from -100 to 100
        size.setStart(new Point3D(-100, -100, 0));
        size.setEnd(new Point3D(100, 100, 0));
        size.setColor(new io.dwg.core.type.CmColor(250));
        b.accept(size);
        for (DwgObject o : objects) {
            b.accept(o);
        }
        Drawing d = b.build();
        assertEquals(0, d.failedCount);
        return d;
    }

    private Renderer renderer() {
        Renderer r = new Renderer();
        r.scale = 1;
        r.imageFolders.add(folder);
        return r;
    }

    private BufferedImage render(Drawing d) {
        return renderer().render(d);
    }

    private static void assertColor(int expected, BufferedImage p, int x, int y) {
        int c = p.getRGB(x + 100 + 20, 100 + 20 - y - 1);
        for (int shift = 0; shift <= 16; shift += 8) {
            assertEquals(expected >> shift & 255, c >> shift & 255, 12, Integer.toHexString(c));
        }
    }
}
