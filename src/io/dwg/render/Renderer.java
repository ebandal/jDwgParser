package io.dwg.render;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.dwg.render.model.BlockHeader;
import io.dwg.render.model.Drawing;
import io.dwg.render.model.Layer;
import io.dwg.render.model.Linetype;
import io.dwg.render.model.entity.Arc;
import io.dwg.render.model.entity.Circle;
import io.dwg.render.model.entity.Dimension;
import io.dwg.render.model.entity.Ellipse;
import io.dwg.render.model.entity.Entity;
import io.dwg.render.model.entity.Face3d;
import io.dwg.render.model.entity.Wipeout;
import io.dwg.render.model.entity.Wireframe;
import io.dwg.render.model.entity.Hatch;
import io.dwg.render.model.entity.Compound;
import io.dwg.render.model.entity.InfiniteLine;
import io.dwg.render.model.entity.Insert;
import io.dwg.render.model.entity.Picture;
import io.dwg.render.model.entity.PolygonMesh;
import io.dwg.render.model.entity.Leader;
import io.dwg.render.model.entity.Line;
import io.dwg.render.model.entity.LwPolyline;
import io.dwg.render.model.entity.MLeader;
import io.dwg.render.model.entity.MText;
import io.dwg.render.model.entity.Point;
import io.dwg.render.model.entity.PolyfaceMesh;
import io.dwg.render.model.entity.Polyline;
import io.dwg.render.model.entity.ShapeFigure;
import io.dwg.render.model.entity.Solid;
import io.dwg.render.model.entity.Spline;
import io.dwg.render.model.entity.Text;
import io.dwg.render.model.entity.Viewport;

/**
 * Draws the model space of a drawing as a top view (WCS X/Y plane) into an image.
 * <ul>
 * <li>Curves : LINE, CIRCLE, ARC, ELLIPSE, SPLINE, LWPOLYLINE (bulges are drawn, widths are not), LEADER, POINT</li>
 * <li>Faces : 3DFACE and polyface meshes as edges, SOLID / TRACE filled</li>
 * <li>HATCH : solid fill, or pattern lines clipped to the boundary</li>
 * <li>TEXT, MTEXT and attributes, with a system font</li>
 * <li>INSERT (including MINSERT grids), MULTILEADER and DIMENSION : the referenced block is expanded</li>
 * </ul>
 * Colors follow the entity, its layer (BYLAYER) or the block reference (BYBLOCK).
 * Entities on frozen or switched-off layers are not drawn. Linetypes are not resolved.
 */
public class Renderer {
    private static final int MAX_BLOCK_DEPTH = 32;
    private static final int COLOR_FOREGROUND = 7;

    // how an item is drawn
    static final int FILL = 0;
    static final int PATTERN = 1;
    static final int STROKE = 2;

    // pattern lines closer than this many pixels are replaced by a translucent fill
    private static final double MIN_PATTERN_SPACING = 3.0;
    private static final int MAX_PATTERN_LINES = 4000;
    private static final int MAX_PATTERN_DASHES = 200_000;
    static final int DENSE_PATTERN_ALPHA = 90;
    /** MINSERT cells drawn beyond the first of each grid: a damaged file can ask for 65535 x 65535. */
    private static final int MAX_GRID_COPIES = 100_000;

    public Color background = Color.BLACK;
    public Color foreground = Color.WHITE;
    /** length of the longer image side in pixels (when neither {@link #scale} nor a fit box is set) */
    public int imageSize = 2000;
    public int margin = 20;
    /** pixels per drawing unit; 0 to size the image by {@link #fitWidth} or {@link #imageSize} instead */
    public double scale;
    /**
     * A box in pixels (a sheet of paper at some resolution) the drawing is fitted into, turned to
     * the drawing's orientation; 0 for none.
     */
    public int fitWidth;
    public int fitHeight;
    /** Whether lines are as wide as their lineweight, or all one pixel; null: as the drawing says (LWDISPLAY). */
    public Boolean lineweights;
    /**
     * The resolution for the lineweights, which are widths on paper; 0 to take it from the paper
     * of the drawing with the picture fitted to it, or 96 pixels per inch without a paper.
     */
    public double pixelsPerMm;
    /**
     * Folders with the shape fonts (.shx) and TrueType fonts of the text styles; the first one that
     * has a font is used. A text whose font is not found is in a system font.
     */
    public List<java.nio.file.Path> fontFolders = new ArrayList<>();
    /**
     * Whether the TrueType fonts installed on this computer are used too, after those of the
     * folders. Without them the picture depends less on the computer.
     */
    public boolean installedFonts = true;

    /**
     * Folders with the picture files of the IMAGEs. A file is looked for by the path in the drawing,
     * seen from each folder, then by its name alone; only files inside the folders are opened. A
     * picture that is not found is drawn as its outline with the path.
     */
    public List<java.nio.file.Path> imageFolders = new ArrayList<>();

    /** The layout to draw, one of {@link Drawing#layouts}; null for the model space. */
    public io.dwg.render.model.Layout layout;

    /** results of the last call of render() */
    public int drawn;               // primitives drawn, after block expansion
    public int insertsExpanded;
    public int hidden;              // primitives and block references skipped : invisible or on a hidden layer
    public int missingBlocks;       // block references whose block is unknown or empty
    /** Viewports the drawing shows shaded or with hidden lines removed: their edges are drawn as lines. */
    public int shadedViewports;

    /** What the colors by layer and by block inside a text are. */
    Layer codeLayer;
    int codeColor;

    static class Item {
        int kind;
        Shape shape;                // in WCS
        Color color;
        Hatch hatch;                // PATTERN : the hatch, its boundary in OCS and OCS -> WCS
        Shape area;
        AffineTransform toWorld;
        Linetype linetype;          // STROKE : or null
        double dashScale;           // from its units to world units
        AffineTransform frame;      // of the block reference: the texts and shapes on it are read inside it
        Shape along;                // the line as the linetype is laid along it, null for the shape itself
        boolean round;              // a circle
        boolean dashThrough;        // the pattern goes on round the corners
        double width;               // STROKE : a constant width in world units, 0 = thin
        float weight;               // STROKE, PATTERN : the lineweight in pixels, at least 1
        Shape taper;                // STROKE : the area of a line of changing width, in WCS
    }

    // linetypes repeating within fewer pixels than this, or this often, are drawn as continuous lines
    static final double MIN_DASH_PATTERN = 3.0;
    static final int MAX_DASH_REPEATS = 50_000;
    /** The colors a gradient is drawn in. */
    private static final int GRADIENT_STEPS = 32;

    private Linetype enclosingDash;             // the linetype BYBLOCK stands for
    double dashScale;
    private int enclosingWeight;                // the lineweight BYBLOCK stands for
    private int weight;                         // that of the entity being added: an index of Lineweights
    private double weightScale;                 // pixels per millimetre of lineweight, 0 = all lines thin
    Linetype dash;                      // that of the entity being added

    private FontFolders fonts;
    private PictureFiles pictures;
    private java.nio.charset.Charset charset;   // that of the drawing
    private final java.util.Map<Object, TextFont> styleFonts = new java.util.HashMap<>();

    private Drawing drawing;
    private Rectangle2D bounds;
    private Rectangle2D clipBounds;             // of what the block references being drawn are clipped to, or null
    private Rectangle2D infiniteBounds;         // a piece of each XLINE and RAY, for a drawing of nothing else
    /**
     * The items are not kept: the entities are walked once to size the picture, then once to draw
     * the items as they are made (a large drawing has hundreds of thousands of them), in the draw
     * order of the entities, so a later one covers an earlier one. While laying out, {@code sink}
     * is null.
     */
    private Canvas sink;
    private int itemCount;
    private int gridCopies;         // MINSERT cells of this walk
    /** The colors of the color indexes 0-256 of this render (the foreground can change between renders). */
    private final Color[] colors = new Color[257];

    /** The size of the output and the world to output transform of the last layout. */
    private int imgW;
    private int imgH;
    private AffineTransform view;

    /**
     * The size in pixels the picture of {@code d} gets with the current settings, as
     * {width, height}; null if there is nothing to draw. (It walks the drawing once.)
     */
    public int[] imageSizeOf(Drawing d) {
        return layout(d) ? new int[] {imgW, imgH} : null;
    }

    /** Where {@link #renderTiles} writes each tile. */
    public interface TileFiles {
        java.io.OutputStream open(int row, int column) throws java.io.IOException;
    }

    /**
     * Draws the picture as PNG tiles of {@code tileSize} pixels (the last row and column are
     * smaller), for pictures too large to hold: it draws a band of the full width at a time,
     * {@code bandBytes} of pixels at most, and writes its rows into the tiles it covers. Each
     * band walks the whole drawing again, so this takes longer the more bands there are. The
     * tiles together are the image {@link #render} makes.
     *
     * @return {width, height, rows, columns}, or null if there is nothing to draw
     */
    public int[] renderTiles(Drawing d, int tileSize, long bandBytes, TileFiles files) throws java.io.IOException {
        if (!layout(d)) {
            return null;
        }
        int columns = (imgW + tileSize - 1) / tileSize;
        int rows = (imgH + tileSize - 1) / tileSize;
        int band = (int) Math.max(1, Math.min(tileSize, bandBytes / (4L * imgW)));
        BufferedImage image = new BufferedImage(imgW, band, BufferedImage.TYPE_INT_RGB);
        int[] pixels = ((java.awt.image.DataBufferInt) image.getRaster().getDataBuffer()).getData();
        for (int row = 0; row < rows; row++) {
            int top = row * tileSize;
            int tileHeight = Math.min(tileSize, imgH - top);
            java.io.OutputStream[] streams = new java.io.OutputStream[columns];
            PngWriter[] writers = new PngWriter[columns];
            try {
                for (int c = 0; c < columns; c++) {
                    streams[c] = files.open(row, c);
                    writers[c] = new PngWriter(streams[c], Math.min(tileSize, imgW - c * tileSize), tileHeight);
                }
                for (int y = top; y < top + tileHeight; y += band) {
                    int bandHeight = Math.min(band, top + tileHeight - y);
                    Graphics2D g = image.createGraphics();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
                    g.setColor(background);
                    g.fillRect(0, 0, imgW, band);
                    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.translate(0, -y);                 // the band is rows y .. y + band of the picture
                    g.clipRect(0, y, imgW, bandHeight);
                    paint(new GraphicsCanvas(g));
                    g.dispose();
                    for (int r = 0; r < bandHeight; r++) {
                        for (int c = 0; c < columns; c++) {
                            writers[c].writeRow(pixels, r * imgW + c * tileSize);
                        }
                    }
                }
                for (PngWriter w : writers) {
                    w.close();
                }
            } finally {
                for (java.io.OutputStream s : streams) {
                    if (s != null) {
                        s.close();
                    }
                }
            }
        }
        return new int[] {imgW, imgH, rows, columns};
    }

    /** @return the image, or null if there is nothing to draw */
    public BufferedImage render(Drawing d) {
        if (!layout(d)) {
            return null;
        }
        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(background);
        g.fillRect(0, 0, imgW, imgH);
        g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        paint(new GraphicsCanvas(g));
        g.dispose();
        return img;
    }

    /**
     * The same picture as {@link #render} as an SVG document: vector paths in output units
     * ({@link #imageSize} for the longer side), lines one unit wide.
     *
     * @return the SVG text, or null if there is nothing to draw
     */
    public String renderSvg(Drawing d) {
        if (!layout(d)) {
            return null;
        }
        VectorCanvas.Svg svg = new VectorCanvas.Svg(imgW, imgH, background);
        paint(svg);
        return svg.finish();
    }

    /**
     * The same picture as {@link #render} as a one-page PDF with vector paths; the page is
     * {@link #imageSize} points on the longer side.
     *
     * @return the PDF bytes, or null if there is nothing to draw
     */
    public byte[] renderPdf(Drawing d) {
        if (!layout(d)) {
            return null;
        }
        VectorCanvas.Pdf pdf = new VectorCanvas.Pdf(imgW, imgH, background);
        paint(pdf);
        return pdf.finish();
    }

    /** Collects the items of the model space and sizes the output; false if there is nothing to draw. */
    private boolean layout(Drawing d) {
        drawing = d;
        if (fonts == null || !fonts.isOf(fontFolders, installedFonts)) {
            fonts = new FontFolders(fontFolders, installedFonts);
        }
        if (pictures == null || !pictures.isOf(imageFolders)) {
            pictures = new PictureFiles(imageFolders);
        }
        styleFonts.clear();
        charset = io.dwg.core.util.DwgStringDecoder.charsetForDwgCodePage(d.codePage);
        bounds = null;
        infiniteBounds = null;
        sink = null;
        itemCount = 0;
        java.util.Arrays.fill(colors, null);
        clipBounds = null;
        drawn = insertsExpanded = hidden = missingBlocks = shadedViewports = 0;
        addAll();
        drawn = itemCount;
        if (bounds == null) {
            bounds = infiniteBounds;
        }
        if (bounds == null) {
            return false;
        }

        double margin = this.margin;
        if (layout != null && layout.sheet != null) {       // the picture is the sheet of paper
            double[] s = layout.sheet;
            bounds = new Rectangle2D.Double(s[0], s[1], s[2] - s[0], s[3] - s[1]);
            margin = 0.0;
        }
        double w = Math.max(bounds.getWidth(), 1e-9);
        double h = Math.max(bounds.getHeight(), 1e-9);
        double scale;
        if (this.scale > 0) {
            scale = this.scale;
        } else if (fitWidth > 0 && fitHeight > 0) {
            // the paper is turned to the drawing: the longer side along the longer extent
            double longer = Math.max(fitWidth, fitHeight), shorter = Math.min(fitWidth, fitHeight);
            double boxW = w >= h ? longer : shorter, boxH = w >= h ? shorter : longer;
            scale = Math.min((boxW - 2.0 * margin) / w, (boxH - 2.0 * margin) / h);
        } else {
            scale = (imageSize - 2.0 * margin) / Math.max(w, h);
        }
        double width = Math.ceil(w * scale) + 2.0 * margin;
        double height = Math.ceil(h * scale) + 2.0 * margin;
        if (!(width < Integer.MAX_VALUE && height < Integer.MAX_VALUE)) {
            throw new IllegalArgumentException(String.format("the image would be %.0f x %.0f pixels", width, height));
        }
        imgW = (int) width;
        imgH = (int) height;
        weightScale = !(lineweights == null ? d.lineweightsShown : lineweights) ? 0.0
                : pixelsPerMm > 0.0 ? pixelsPerMm
                : layout == null ? paperResolution(d)
                : layout.millimetres > 0.0 ? scale / layout.millimetres : 96.0 / 25.4;

        // world -> image : move the lower-left corner to the origin, scale, flip Y
        view = new AffineTransform();
        view.translate(margin, imgH - margin);
        view.scale(scale, -scale);
        view.translate(-bounds.getMinX(), -bounds.getMinY());
        return true;
    }

    /** The pixels per millimetre when the picture is fitted to the paper of the drawing, turned to it. */
    private double paperResolution(Drawing d) {
        if (!(d.paperWidth > 0.0 && d.paperHeight > 0.0)) {
            return 96.0 / 25.4;
        }
        return Math.max(Math.max(imgW, imgH) / Math.max(d.paperWidth, d.paperHeight),
                Math.min(imgW, imgH) / Math.min(d.paperWidth, d.paperHeight));
    }

    /** Adds the entities of the model space, or those of the layout and what its viewports show. */
    private void addAll() {
        gridCopies = 0;
        weight = enclosingWeight = Entity.LINEWEIGHT_DEFAULT;
        enclosingDash = null;
        viewportFrozen = java.util.Collections.emptySet();
        viewportDashes = 1.0;
        if (layout == null) {
            addEntities(drawing.modelSpace, Placement.of(new AffineTransform()), null, COLOR_FOREGROUND, new HashSet<>());
            return;
        }
        if (layout.viewportsFirst) {
            for (Entity e : layout.entities) {
                if (e instanceof Viewport) {
                    addView((Viewport) e);
                }
            }
        }
        for (Entity e : layout.entities) {
            if (e instanceof Viewport && !layout.viewportsFirst) {
                addView((Viewport) e);
            }
            addEntities(java.util.Collections.singletonList(e), Placement.of(new AffineTransform()), null, COLOR_FOREGROUND, new HashSet<>());
        }
    }

    /**
     * What a viewport shows: the model space, moved and scaled to the paper and cut at the edge of the
     * window. It is seen even when the layer of the viewport is off or frozen (settled on the samples).
     */
    private void addView(Viewport v) {
        if (!v.on || v.invisible || !(v.viewHeight > 0.0) || !(v.width > 0.0) || !(v.height > 0.0)) {
            return;
        }
        Path2D.Double area = v.clip == null ? null : edgeOf(v.clip);
        if (area == null) {
            area = new Path2D.Double(new Rectangle2D.Double(v.center[0] - v.width / 2, v.center[1] - v.height / 2,
                    v.width, v.height));
        }
        double scale;
        Placement at;
        if (v.isPlan()) {
            scale = v.height / v.viewHeight;
            AffineTransform t = AffineTransform.getTranslateInstance(v.center[0], v.center[1]);
            t.scale(scale, scale);
            t.translate(-v.viewCenter[0], -v.viewCenter[1]);
            t.rotate(v.twist);
            t.translate(-v.target[0], -v.target[1]);
            at = Placement.of(t);
        } else {
            if (!(Camera.length(v.direction) > 0.0)) {
                return;
            }
            Camera camera = new Camera(v);
            scale = camera.scale;
            at = Placement.of(camera);
            modelView.start();
            if (v.shaded) {
                shadedViewports++;
            }
        }
        clipBounds = area.getBounds2D();
        viewportFrozen = v.frozenLayers;
        viewportDashes = drawing.paperLinetypeScale ? 1.0 : scale;
        if (sink != null) {
            sink.clip(view.createTransformedShape(area));
        }
        try {
            addEntities(drawing.modelSpace, at, null, COLOR_FOREGROUND, new HashSet<>());
        } finally {
            clipBounds = null;
            viewportFrozen = java.util.Collections.emptySet();
            viewportDashes = 1.0;
            if (sink != null) {
                sink.unclip();
            }
        }
    }

    /** Draws what a camera looks at. */
    private final ModelView modelView = new ModelView(this);

    /** The area inside of a closed curve, or null. */
    private Path2D.Double edgeOf(Entity e) {
        Path2D.Double path = e instanceof Circle ? circlePath((Circle) e)
                : e instanceof Ellipse ? ellipsePath((Ellipse) e)
                : e instanceof LwPolyline ? polylinePath((LwPolyline) e)
                : e instanceof Polyline ? oldPolylinePath((Polyline) e)
                : e instanceof Spline ? splinePath((Spline) e)
                : e instanceof Wireframe ? wireframePath((Wireframe) e) : null;
        if (path == null || path.getCurrentPoint() == null) {
            return null;
        }
        path.setWindingRule(Path2D.WIND_EVEN_ODD);
        return path;
    }

    /** A SHAPE: null when its file is not found or does not have it. */
    private Path2D.Double shapePath(ShapeFigure s) {
        return shapePath(s, new Ocs(s.extrusion).toAffine(s.insertion[2]));
    }

    /** @param t from the plane of the shape; changed */
    Path2D.Double shapePath(ShapeFigure s, AffineTransform t) {
        ShxFont file = fonts.shapes(drawing.textStyles.get(s.styleHandle));
        ShxFont.Glyph g = file == null ? null : file.glyph(s.number);
        if (g == null) {
            return null;
        }
        t.translate(s.insertion[0], s.insertion[1]);
        t.rotate(s.rotation);
        t.concatenate(new AffineTransform(s.scale * s.widthFactor, 0.0, s.scale * Math.tan(s.oblique), s.scale, 0.0, 0.0));
        return new Path2D.Double(g.path, t);
    }

    private static Path2D.Double splinePath(Spline s) {
        return polygon(s.controlPoints.length > 0
                ? Curves.nurbs(s.degree, s.knots, s.controlPoints, s.weights)
                : Curves.through(s.fitPoints, s.startTangent, s.endTangent, s.knotParameter), false);
    }

    /** The layers frozen in the viewport whose content is being added, and the factor of its linetypes. */
    private Set<Long> viewportFrozen = java.util.Collections.emptySet();
    private double viewportDashes = 1.0;

    private boolean isFrozen(Layer layer) {
        return layer != null && (layer.frozen || viewportFrozen.contains(layer.handle));
    }

    private boolean isHidden(Layer layer) {
        return layer != null && (layer.off || isFrozen(layer) || layout != null && !layer.plotted);
    }

    /** Draws the items in the order of the entities. */
    private void paint(Canvas c) {
        int keepHidden = hidden, keepExpanded = insertsExpanded, keepMissing = missingBlocks, keepShaded = shadedViewports;
        try {
            sink = c;
            addAll();
        } finally {
            sink = null;
            shadedViewports = keepShaded;
            hidden = keepHidden;                // the counts are those of the layout
            insertsExpanded = keepExpanded;
            missingBlocks = keepMissing;
        }
    }

    /** Draws one item on the canvas. */
    private void emit(Item item) {
        if (item.kind == PATTERN) {
            drawPattern(sink, view, item);
        } else if (item.kind == STROKE) {
            Shape line = view.createTransformedShape(item.shape);
            double pixels = view.getScaleX();
            if (item.linetype != null) {
                Linetype l = item.linetype;
                double units = item.dashScale * pixels;
                line = Dashes.apply(line, item.along == null ? line : view.createTransformedShape(item.along), l.dashes, units,
                        item.dashThrough, item.round, MIN_DASH_PATTERN, MAX_DASH_REPEATS,
                        l.symbols == null ? null : (k, x, y, dx, dy) -> {
                            if (l.symbols[k] != null) {
                                drawSymbol(l.symbols[k], x, y, dx, -dy, units, item);
                            }
                        });
            }
            if (item.taper != null) {
                sink.fill(view.createTransformedShape(item.taper), item.color);
            }
            if (item.width * pixels > 1.0) {
                sink.fill(new BasicStroke((float) (item.width * pixels), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
                        .createStrokedShape(line), item.color);
            } else {
                sink.draw(line, item.color, item.width > 0.0 || item.taper != null ? 1f : item.weight);
            }
        } else {
            sink.fill(view.createTransformedShape(item.shape), item.color);
        }
    }

    /**
     * A text or shape of a linetype: at (x, y) of the output, on a line in the direction (dx, dy), y up;
     * {@code units} are the pixels of a unit of the linetype.
     */
    private void drawSymbol(Linetype.Symbol s, double x, double y, double dx, double dy, double units, Item item) {
        double[] middle = new double[2];
        boolean[] stroked = new boolean[1];
        Shape figure = symbolShape(s, middle, stroked);
        if (figure == null) {
            return;
        }
        AffineTransform t = AffineTransform.getTranslateInstance(x, y);
        t.scale(units, -units);
        placeSymbol(t, s, Math.atan2(dy, dx), s.upright && isUpsideDown(dx, dy, item.frame), middle);
        Shape placed = t.createTransformedShape(figure);
        if (stroked[0]) {
            sink.draw(placed, item.color, item.weight);
        } else {
            sink.fill(placed, item.color);
        }
    }

    /** Adds to {@code t} the place of a symbol on a line at the angle {@code line}, y up. */
    static void placeSymbol(AffineTransform t, Linetype.Symbol s, double line, boolean over, double[] middle) {
        double turn = s.absolute ? s.rotation - line : s.rotation;
        t.rotate(line);
        t.translate(s.x, s.y);
        if (s.upright) {                    // a text turns around its middle, a shape around its start
            t.translate(middle[0], middle[1]);
            t.rotate(over ? turn + Math.PI : turn);
            t.translate(-middle[0], -middle[1]);
        } else {
            t.rotate(turn);
        }
    }

    /** Whether a text along the direction would be upside down inside the block, whatever its reference does to it. */
    static boolean isUpsideDown(double dx, double dy, AffineTransform frame) {
        double[] d = { dx, dy };
        if (frame != null && Math.abs(frame.getDeterminant()) > 0.0) {
            try {
                frame.createInverse().deltaTransform(d, 0, d, 0, 1);
            } catch (java.awt.geom.NoninvertibleTransformException ex) {
                return false;
            }
        }
        return d[0] < -1e-6 * Math.hypot(d[0], d[1]);
    }

    /** A text or shape of a linetype in the units of the linetype, from its start; null when its font is not found. */
    Shape symbolShape(Linetype.Symbol s, double[] middle, boolean[] stroked) {
        io.dwg.render.model.TextStyle style = drawing.textStyles.get(s.styleHandle);
        if (s.text == null) {
            stroked[0] = true;
            ShxFont file = fonts.shapes(style);
            ShxFont.Glyph g = file == null ? null : file.glyph(s.shape);
            return g == null ? null : AffineTransform.getScaleInstance(s.scale, s.scale).createTransformedShape(g.path);
        }
        TextFont font = styleFonts.computeIfAbsent(s.styleHandle, h -> fonts.font(style, charset));
        stroked[0] = font.isStroked();
        // the width factor and slant of the style do not count here (settled on the samples)
        double height = s.scale * (style != null && style.fixedHeight > 0.0 ? style.fixedHeight : 1.0);
        middle[0] = font.width(TextShapes.plain(s.text)) * height / 2;
        middle[1] = height / 2;
        return TextShapes.aligned(font, s.text, height, 1.0, 0.0, 0, 0)[0];
    }

    // ---- for ModelView

    /** Whether items are drawn, not only their extents taken. */
    boolean isDrawing() {
        return sink != null;
    }

    double pixels() {
        return view.getScaleX();
    }

    /** Of a unit of the paper. */
    double millimetres() {
        return layout != null && layout.millimetres > 0.0 ? layout.millimetres : 1.0;
    }

    boolean isPaperLinetypeScale() {
        return drawing.paperLinetypeScale;
    }

    Shape toOutput(Shape s) {
        return view.createTransformedShape(s);
    }

    AffineTransform fromOutput() {
        try {
            return view.createInverse();
        } catch (java.awt.geom.NoninvertibleTransformException e) {
            return null;
        }
    }

    Rectangle2D output() {
        return new Rectangle2D.Double(0.0, 0.0, imgW, imgH);
    }

    /** Draws lines inside an area, both on the paper. */
    void drawLinesIn(Shape lines, Shape area, Color color) {
        sink.drawClipped(toOutput(lines), toOutput(area), color, lineWidth());
    }

    /** @param toPaper the pixels of the picture to the paper */
    void drawPicture(BufferedImage picture, AffineTransform toPaper, Shape area) {
        AffineTransform t = new AffineTransform(view);
        t.concatenate(toPaper);
        drawPictureOutput(picture, t, area);
    }

    void drawPictureOutput(BufferedImage picture, AffineTransform toOutput, Shape area) {
        sink.clip(toOutput(area));
        sink.picture(picture, toOutput);
        sink.unclip();
    }

    /** Where the items are drawn, in output coordinates (y down). */
    interface Canvas {
        void fill(Shape s, Color c);

        /** Draws lines {@code width} wide, with round caps and joins. */
        void draw(Shape s, Color c, float width);

        /** Draws {@code lines} clipped to {@code clip}. */
        void drawClipped(Shape lines, Shape clip, Color c, float width);

        /** Clips what is drawn until {@link #unclip} to {@code area} too. */
        void clip(Shape area);

        /** Ends the last {@link #clip}. */
        void unclip();

        /** @param toOutput the pixels of the picture, y down from its upper left corner, to the output */
        void picture(BufferedImage picture, AffineTransform toOutput);
    }

    /** The larger side of a pixel in the output. */
    static double pixelSize(AffineTransform toOutput) {
        return Math.max(Math.max(Math.hypot(toOutput.getScaleX(), toOutput.getShearY()),
                Math.hypot(toOutput.getShearX(), toOutput.getScaleY())), 1e-9);
    }

    /** A canvas on a Graphics2D: the PNG output. */
    private static final class GraphicsCanvas implements Canvas {
        private final Graphics2D g;
        private final List<Shape> outerClips = new ArrayList<>();
        private float width = 1f;           // that of the stroke set

        GraphicsCanvas(Graphics2D g) {
            this.g = g;
        }

        private void setWidth(float width) {
            if (width != this.width) {
                this.width = width;
                g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            }
        }

        @Override
        public void fill(Shape s, Color c) {
            g.setColor(c);
            g.fill(s);
        }

        @Override
        public void draw(Shape s, Color c, float width) {
            g.setColor(c);
            setWidth(width);
            g.draw(s);
        }

        @Override
        public void drawClipped(Shape lines, Shape clip, Color c, float width) {
            g.setColor(c);
            setWidth(width);
            Graphics2D g2 = (Graphics2D) g.create();
            g2.clip(clip);
            g2.draw(lines);
            g2.dispose();
        }

        @Override
        public void clip(Shape area) {
            outerClips.add(g.getClip());
            g.clip(area);
        }

        @Override
        public void unclip() {
            g.setClip(outerClips.remove(outerClips.size() - 1));
        }

        @Override
        public void picture(BufferedImage picture, AffineTransform toOutput) {
            double size = pixelSize(toOutput);
            AffineTransform t = new AffineTransform(toOutput);
            BufferedImage p = picture;
            Object smooth = RenderingHints.VALUE_INTERPOLATION_BILINEAR;
            if (size <= 0.5) {
                int n = (int) Math.min(1.0 / size, Math.max(p.getWidth(), p.getHeight()));
                p = PictureFiles.reduced(p, n);
                t.scale(n, n);
            } else if (size > 1.5 && (long) p.getWidth() * p.getHeight() <= 2_000_000L) {
                p = PictureFiles.enlarged(p, 3);    // so only the edges of the pixels are smoothed
                t.scale(1.0 / 3.0, 1.0 / 3.0);
                smooth = RenderingHints.VALUE_INTERPOLATION_BICUBIC;
            }
            Object hint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, smooth);
            g.drawImage(p, t, null);
            if (hint != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, hint);
            }
        }
    }

    /**
     * @param at          block coordinates -> the space the block is in
     * @param insertLayer layer of the enclosing block reference, null at the top level
     * @param insertColor resolved color index of the enclosing block reference
     * @param blockStack  handles of the blocks being expanded, to stop on circular references
     */
    private void addEntities(List<? extends Entity> entities, Placement at, Layer insertLayer,
                             int insertColor, Set<Long> blockStack) {
        for (Entity e : entities) {
            // inside a block, entities on layer "0" take the layer of the block reference
            Layer layer = drawing.layers.get(e.layerHandle);
            if (layer != null && layer.isLayerZero() && insertLayer != null) {
                layer = insertLayer;
            }
            boolean invisibleAttribute = e instanceof Text && ((Text) e).attribute && (((Text) e).attributeFlags & 1) != 0;
            // a block reference on a layer that is off still shows what the block has on other layers
            boolean hiddenLayer = e instanceof Insert ? isFrozen(layer) : isHidden(layer);
            if (e.invisible || invisibleAttribute || hiddenLayer) {
                hidden++;
                continue;
            }
            int color = resolve(e.color, layer, insertColor);
            weight = resolveWeight(e.lineweight, layer, enclosingWeight);
            Linetype pattern = drawing.linetypes.isEmpty() ? null
                    : e.ltypeFlags == 1 ? enclosingDash
                    : drawing.linetypes.get(e.ltypeFlags == 3 ? e.ltypeHandle
                            : e.ltypeFlags == 0 && layer != null ? layer.ltypeHandle : 0L);
            dash = pattern;
            dashScale = viewportDashes * drawing.linetypeScale * (e.ltypeScale > 0.0 ? e.ltypeScale : 1.0);
            codeLayer = layer;
            codeColor = insertColor;

            if (e instanceof Insert) {
                Insert ins = (Insert) e;
                BlockHeader block = drawing.blocks.get(ins.blockHandle);
                if (block == null) {
                    missingBlocks++;
                } else {
                    addClipped(ins, block, at, layer, color, blockStack);
                    continue;
                }
                addEntities(ins.attribs, at, layer, color, blockStack);
            } else if (e instanceof Dimension) {
                // the block of a dimension is drawn in place
                Dimension d = (Dimension) e;
                Placement own = at;
                if (at.plan == null) {
                    own = at.with(Placement.multiply(Placement.ocs(d.extrusion), Placement.translation(0.0, 0.0, d.elevation)));
                } else if (d.extrusion != null) {
                    own = at.with(new Ocs(d.extrusion).toAffine(d.elevation));
                }
                addBlock(d.blockHandle, own, layer, color, blockStack);
            } else if (e instanceof MLeader) {
                addMLeader((MLeader) e, at, layer, color, blockStack);
            } else if (e instanceof Compound) {
                int ownWeight = weight;
                List<Entity> parts = e instanceof Picture ? addPicture((Picture) e, at, colorOf(color))
                        : ((Compound) e).parts;
                for (Entity part : parts) {
                    Layer partLayer = drawing.layers.getOrDefault(part.layerHandle, layer);
                    if (partLayer != null && partLayer.isLayerZero() && insertLayer != null) {
                        partLayer = insertLayer;
                    }
                    if (partLayer != layer) {
                        if (isHidden(partLayer)) {     // not yet checked against a file
                            hidden++;
                            continue;
                        }
                        weight = resolveWeight(e.lineweight, partLayer, enclosingWeight);
                        dash = e.ltypeFlags == 0 ? drawing.linetypes.get(partLayer.ltypeHandle) : pattern;
                    } else {
                        weight = ownWeight;
                        dash = pattern;
                    }
                    Color partColor = colorOf(resolve(part.color, partLayer, color));
                    if (part instanceof InfiniteLine) {
                        addInfiniteLine((InfiniteLine) part, at, partColor);
                    } else {
                        addPrimitive(part, at, partColor);
                    }
                }
            } else if (e instanceof InfiniteLine) {
                addInfiniteLine((InfiniteLine) e, at, colorOf(color));
            } else if (e instanceof Leader) {
                addLeader((Leader) e, at, layer, color, blockStack);
            } else {
                addPrimitive(e, at, colorOf(color));
            }
        }
    }

    /** The color index to draw with: BYLAYER is the layer's, BYBLOCK the enclosing object's. */
    static int resolve(int color, Layer layer, int enclosing) {
        if (color == Entity.COLOR_BYLAYER) {
            return layer == null ? COLOR_FOREGROUND : Math.abs(layer.color);
        }
        return color == Entity.COLOR_BYBLOCK ? enclosing : color;
    }

    /** The lineweight to draw with, as {@link #resolve} for colors. */
    private static int resolveWeight(int weight, Layer layer, int enclosing) {
        if (weight == Entity.LINEWEIGHT_BYLAYER) {
            return layer == null ? Entity.LINEWEIGHT_DEFAULT : layer.lineweight;
        }
        return weight == Entity.LINEWEIGHT_BYBLOCK ? enclosing : weight;
    }

    /** The width in pixels of the lines of the entity being added. */
    float lineWidth() {
        return (float) Math.max(1.0, Lineweights.millimetres(weight) * weightScale);
    }

    /** An INSERT with its attributes, clipped to its boundary if it has one. */
    private void addClipped(Insert ins, BlockHeader block, Placement at, Layer layer, int color,
                            Set<Long> blockStack) {
        if (ins.clip == null || block.xrefPath != null) {    // the path of an xref is not clipped
            addInsert(ins, block, at, layer, color, blockStack);
            return;
        }
        List<double[]> points = java.util.Arrays.asList(ins.clip);
        Path2D.Double area = polygon(points, true);
        area.setWindingRule(Path2D.WIND_EVEN_ODD);
        if (at.plan == null) {
            modelView.pushClip(at.with(insertMatrix(ins, block, 0.0, 0.0)), area, ins.clipInverted);
            try {
                addInsert(ins, block, at, layer, color, blockStack);
            } finally {
                modelView.popClip();
            }
            return;
        }
        area.transform(at.with(insertTransform(ins, block, 0.0, 0.0)).plan);
        Rectangle2D outer = clipBounds;
        if (!ins.clipInverted) {
            clipBounds = outer == null ? area.getBounds2D() : outer.createIntersection(area.getBounds2D());
        }
        if (sink != null) {
            area.transform(view);
            if (ins.clipInverted) {             // all of the picture but the area
                area.append(new Rectangle2D.Double(-1.0, -1.0, imgW + 2.0, imgH + 2.0), false);
            }
            sink.clip(area);
        }
        try {
            addInsert(ins, block, at, layer, color, blockStack);
        } finally {
            clipBounds = outer;
            if (sink != null) {
                sink.unclip();
            }
        }
    }

    /** The block of an INSERT and its attributes, once per cell of its grid (a MINSERT has more than one). */
    private void addInsert(Insert ins, BlockHeader block, Placement at, Layer layer, int color,
                           Set<Long> blockStack) {
        int rows = Math.max(1, ins.rowCount);
        int cols = Math.max(1, ins.columnCount);
        if (drawing.entitiesOf(ins.blockHandle).isEmpty()) {
            rows = cols = 1;                    // counted once as missing
        }
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                if ((row > 0 || col > 0) && ++gridCopies > MAX_GRID_COPIES) {
                    return;
                }
                double dx = col * ins.columnSpacing, dy = row * ins.rowSpacing;
                Placement t = at.plan != null ? at.with(insertTransform(ins, block, dx, dy))
                        : at.with(insertMatrix(ins, block, dx, dy));
                addBlock(ins.blockHandle, t, layer, color, blockStack);
                // attributes are in the coordinates of the space the block reference is in, those of the first cell
                Placement cell = at;
                if (at.plan == null) {
                    double c = Math.cos(ins.rotation), s = Math.sin(ins.rotation);
                    double[] m = Placement.multiply(Placement.ocs(ins.extrusion),
                            Placement.translation(c * dx - s * dy, s * dx + c * dy, 0.0));
                    cell = at.with(Placement.translation(m[3], m[7], m[11]));
                } else if (row > 0 || col > 0) {
                    AffineTransform turn = new Ocs(ins.extrusion).toAffine(0.0);
                    turn.rotate(ins.rotation);
                    double[] d = { dx, dy };
                    turn.deltaTransform(d, 0, d, 0, 1);
                    cell = at.with(AffineTransform.getTranslateInstance(d[0], d[1]));
                }
                addEntities(ins.attribs, cell, layer, color, blockStack);
            }
        }
    }

    private void addBlock(long blockHandle, Placement at, Layer layer, int color, Set<Long> blockStack) {
        List<Entity> content = drawing.entitiesOf(blockHandle);
        if (content.isEmpty()) {
            missingBlocks++;
            return;
        }
        if (blockStack.size() >= MAX_BLOCK_DEPTH || !blockStack.add(blockHandle)) {
            return;
        }
        insertsExpanded++;
        Linetype outer = enclosingDash;
        Linetype own = dash;
        double ownScale = dashScale;
        enclosingDash = own;
        int outerWeight = enclosingWeight;
        int ownWeight = weight;
        enclosingWeight = ownWeight;
        addEntities(content, at, layer, color, blockStack);
        enclosingDash = outer;
        enclosingWeight = outerWeight;
        weight = ownWeight;
        dash = own;
        dashScale = ownScale;
        blockStack.remove(blockHandle);
    }

    // block coordinates -> coordinates of the space the block reference is in :
    // OCS(extrusion) * translate(insertion) * rotate * translate(dx, dy) * scale * translate(-base point)
    // dx, dy : the cell of a MINSERT grid; the spacing turns with the block but does not scale with it
    private AffineTransform insertTransform(Insert ins, BlockHeader block, double dx, double dy) {
        AffineTransform t = new Ocs(ins.extrusion).toAffine(ins.insertion[2]);
        t.translate(ins.insertion[0], ins.insertion[1]);
        t.rotate(ins.rotation);
        t.translate(dx, dy);
        t.scale(ins.scale[0], ins.scale[1]);
        t.translate(-block.basePoint[0], -block.basePoint[1]);
        return t;
    }

    /** {@link #insertTransform} with the Z coordinates. */
    private static double[] insertMatrix(Insert ins, BlockHeader block, double dx, double dy) {
        double[] m = Placement.multiply(Placement.ocs(ins.extrusion),
                Placement.translation(ins.insertion[0], ins.insertion[1], ins.insertion[2]));
        return Placement.multiply(Placement.multiply(m, turned(ins.rotation, ins.scale, dx, dy)),
                Placement.translation(-block.basePoint[0], -block.basePoint[1], -block.basePoint[2]));
    }

    /** Scaled, moved by (dx, dy), then turned around Z. */
    private static double[] turned(double angle, double[] scale, double dx, double dy) {
        double c = Math.cos(angle), s = Math.sin(angle);
        return new double[] { c * scale[0], -s * scale[1], 0.0, c * dx - s * dy,
                s * scale[0], c * scale[1], 0.0, s * dx + c * dy, 0.0, 0.0, scale[2], 0.0 };
    }

    /** The leader lines, the text and the block of a MULTILEADER whose own color is {@code color}. */
    private void addMLeader(MLeader m, Placement at, Layer layer, int color, Set<Long> blockStack) {
        int own = weight;
        for (Leader l : m.lines) {
            weight = resolveWeight(l.lineweight, layer, own);
            addLeader(l, at, layer, resolve(l.color, layer, color), blockStack);
        }
        weight = own;
        if (m.text != null) {
            codeLayer = layer;
            codeColor = color;
            addPrimitive(m.text, at, colorOf(resolve(m.text.color, layer, color)));
            Wireframe frame = m.frameGap < 0.0 ? null : textFrame(m);
            if (frame != null) {
                // in the color of the leader lines
                int c = m.lines.isEmpty() ? color : resolve(m.lines.get(0).color, layer, color);
                addPrimitive(frame, at, colorOf(c));
            }
        }
        if (m.blockHandle != 0L) {
            BlockHeader block = drawing.blocks.get(m.blockHandle);
            if (block == null) {
                missingBlocks++;
            } else {
                Placement t = at.plan != null ? at.with(mleaderBlockTransform(m, block)) : at.with(mleaderBlockMatrix(m, block));
                addBlock(m.blockHandle, t, layer, resolve(m.blockColor, layer, color), blockStack);
                addEntities(m.blockTexts, t, layer, resolve(m.blockColor, layer, color), blockStack);
            }
        }
    }

    /** The frame round the text of a MULTILEADER, turned with it; on the leader's side it reaches the landing. */
    private Wireframe textFrame(MLeader m) {
        double[] extent = new double[4];
        Path2D.Double text = joined(mtextPieces(m.text, extent));
        if (text == null) {
            return null;
        }
        AffineTransform toWorld = AffineTransform.getTranslateInstance(m.text.insertion[0], m.text.insertion[1]);
        toWorld.rotate(Math.atan2(m.text.xAxis[1], m.text.xAxis[0]));
        AffineTransform toText;
        try {
            toText = toWorld.createInverse();
        } catch (java.awt.geom.NoninvertibleTransformException e) {
            return null;
        }
        Rectangle2D b = text.createTransformedShape(toText).getBounds2D();
        boolean sideways = m.text.direction == MText.SIDEWAYS && !fontOf(m.text).isStroked();
        double x0 = (sideways ? extent[2] : b.getMinX()) - m.frameGap;
        double x1 = (sideways ? extent[3] : b.getMaxX()) + m.frameGap;
        double y0 = (sideways ? extent[1] : Math.min(b.getMinY(), extent[1])) - m.frameGap;
        double y1 = (sideways ? extent[0] : Math.max(b.getMaxY(), extent[0])) + m.frameGap;
        if (m.contentBase != null) {
            double[] base = { m.contentBase[0], m.contentBase[1] };
            toText.transform(base, 0, base, 0, 1);
            x0 = Math.min(x0, base[0]);
            x1 = Math.max(x1, base[0]);
        }
        double[] p = { x0, y0, x1, y0, x1, y1, x0, y1, x0, y0 };
        toWorld.transform(p, 0, p, 0, 5);
        double[][] wire = new double[5][];
        for (int i = 0; i < 5; i++) {
            wire[i] = new double[] { p[2 * i], p[2 * i + 1], m.text.insertion[2] };
        }
        Wireframe frame = new Wireframe();
        frame.wires.add(wire);
        return frame;
    }

    static boolean isCurved(Leader l) {
        return l.pathType == 1 && (l.points.length > 2 || l.points.length == 2 && l.endTangent != null);
    }

    /** A leader line and the arrow head at its first point. */
    private void addLeader(Leader l, Placement at, Layer layer, int color, Set<Long> blockStack) {
        addPrimitive(l, at, colorOf(color));
        if (!(l.arrowSize > 0.0) || l.points.length < 2) {
            return;
        }
        double[] tip = l.points[0];
        double[] next = isCurved(l) ? Curves.leader(l.points, l.endTangent).get(1) : l.points[1];
        if (at.plan == null) {
            Placement arrow = modelView.arrow(l, tip, next, at);
            if (arrow != null && l.arrowBlock != 0L) {
                addBlock(l.arrowBlock, arrow, layer, color, blockStack);
            } else if (arrow != null) {
                addPrimitive(modelView.arrowHead(), arrow, colorOf(color));
            }
            return;
        }
        double dx = tip[0] - next[0], dy = tip[1] - next[1];
        double length = Math.hypot(dx, dy);
        if (!(length > 0.0)) {
            return;
        }
        if (l.arrowBlock != 0L) {
            // an arrow block is one unit long, its tip in the origin, pointing along +X
            AffineTransform t = AffineTransform.getTranslateInstance(tip[0], tip[1]);
            t.rotate(dx, dy);
            t.scale(l.arrowSize, l.arrowSize);
            addBlock(l.arrowBlock, at.with(t), layer, color, blockStack);
            return;
        }
        // closed filled: a third as wide as long
        dx *= l.arrowSize / length;
        dy *= l.arrowSize / length;
        double[] a = { tip[0] - dx - dy / 6, tip[1] - dy + dx / 6 };
        double[] b = { tip[0] - dx + dy / 6, tip[1] - dy - dx / 6 };
        Solid head = new Solid();
        head.corners = new double[][] { { tip[0], tip[1] }, a, b, b };
        head.extrusion = new double[] { 0.0, 0.0, 1.0 };
        addPrimitive(head, at, colorOf(color));
    }

    /** An XLINE or RAY, cut at the edges of the picture. */
    private void addInfiniteLine(InfiniteLine e, Placement at, Color color) {
        if (at.plan == null) {
            double[] seen = at.camera.endless(at.point(e.base), at.vector(e.direction[0], e.direction[1], e.direction[2]), e.ray);
            if (seen != null && seen[4] == 0.0) {
                addEndless(new double[] { seen[0], seen[1] }, new double[] { seen[2], seen[3] }, e.ray, color);
            } else if (seen != null) {
                addItem(STROKE, new java.awt.geom.Line2D.Double(seen[0], seen[1], seen[0] + seen[2], seen[1] + seen[3]), color);
            }
            return;
        }
        double[] p = { e.base[0], e.base[1] };
        double[] d = { e.direction[0], e.direction[1] };
        at.plan.transform(p, 0, p, 0, 1);
        at.plan.deltaTransform(d, 0, d, 0, 1);
        addEndless(p, d, e.ray, color);
    }

    /** @param p a point in WCS of the picture, or on the paper; changed, as is the direction {@code d} */
    private void addEndless(double[] p, double[] d, boolean ray, Color color) {
        double length = Math.hypot(d[0], d[1]);
        double check = p[0] + p[1] + length;
        if (!(length > 0.0) || Double.isNaN(check) || Double.isInfinite(check)) {
            return;                             // seen from its end, or damaged
        }
        d[0] /= length;
        d[1] /= length;
        if (sink == null) {
            itemCount++;
            double back = ray ? 0.0 : 1.0;
            Rectangle2D piece = new Rectangle2D.Double(p[0] - back * d[0], p[1] - back * d[1], 0.0, 0.0);
            piece.add(p[0] + d[0], p[1] + d[1]);
            if (infiniteBounds == null) {
                infiniteBounds = piece;
            } else {
                infiniteBounds.add(piece);
            }
            return;
        }
        // in the picture : point + t * direction for the t inside of both ranges
        view.transform(p, 0, p, 0, 1);
        view.deltaTransform(d, 0, d, 0, 1);
        double from = ray ? 0.0 : Double.NEGATIVE_INFINITY, to = Double.POSITIVE_INFINITY;
        double[] size = { imgW, imgH };
        for (int i = 0; i < 2; i++) {
            if (Math.abs(d[i]) < 1e-12 * Math.hypot(d[0], d[1])) {
                if (p[i] < 0.0 || p[i] > size[i]) {
                    return;
                }
                continue;
            }
            double t0 = -p[i] / d[i], t1 = (size[i] - p[i]) / d[i];
            from = Math.max(from, Math.min(t0, t1));
            to = Math.min(to, Math.max(t0, t1));
        }
        if (from < to) {
            sink.draw(new java.awt.geom.Line2D.Double(p[0] + from * d[0], p[1] + from * d[1],
                    p[0] + to * d[0], p[1] + to * d[1]), color, lineWidth());
        }
    }

    private static AffineTransform mleaderBlockTransform(MLeader m, BlockHeader block) {
        double[] a = m.blockMatrix;
        if (a != null) {
            return new AffineTransform(a[0], a[4], a[1], a[5], a[3], a[7]);
        }
        AffineTransform t = new AffineTransform();
        if (m.blockLocation != null) {
            t.translate(m.blockLocation[0], m.blockLocation[1]);
        }
        t.rotate(m.blockRotation);
        t.scale(m.blockScale[0], m.blockScale[1]);
        t.translate(-block.basePoint[0], -block.basePoint[1]);
        return t;
    }

    private static double[] mleaderBlockMatrix(MLeader m, BlockHeader block) {
        if (m.blockMatrix != null) {
            return java.util.Arrays.copyOf(m.blockMatrix, 12);
        }
        double[] at = m.blockLocation == null ? new double[3] : m.blockLocation;
        return Placement.multiply(Placement.multiply(Placement.translation(at[0], at[1], at[2]),
                turned(m.blockRotation, m.blockScale, 0.0, 0.0)),
                Placement.translation(-block.basePoint[0], -block.basePoint[1], -block.basePoint[2]));
    }

    /** Draws the picture of an IMAGE; returns what is drawn over it: its frame, or what stands for it. */
    private List<Entity> addPicture(Picture p, Placement at, Color color) {
        PictureFiles.Found file = pictures.find(p.path);
        List<Entity> without = p.frame || p.parts.isEmpty() ? p.parts : p.parts.subList(1, p.parts.size());
        if (file == null) {
            return without;
        }
        // a file with more pixels than the entity says is larger: the size of a pixel stays
        io.dwg.render.model.entity.Wireframe outline = p.outline(file.width, file.height);
        List<Entity> frame = p.frame ? java.util.Collections.<Entity>singletonList(outline)
                : java.util.Collections.<Entity>emptyList();
        if (at.plan == null) {
            boolean drawn = p.loaded && p.shown && p.shownTurned;
            return !drawn || modelView.picture(p, file, pictures, at, color) ? frame : without;
        }
        AffineTransform transform = at.plan;
        AffineTransform t = new AffineTransform(transform);
        t.concatenate(new AffineTransform(p.u[0], p.u[1], -p.v[0], -p.v[1],
                p.origin[0] + p.v[0] * file.height, p.origin[1] + p.v[1] * file.height));
        boolean turned = Math.min(Math.abs(t.getScaleX()), Math.abs(t.getShearY())) > 1e-6 * pixelSize(t);
        if (!p.loaded || !p.shown || turned && !p.shownTurned || Math.abs(t.getDeterminant()) == 0.0) {
            return frame;
        }
        Path2D.Double edges = new Path2D.Double(new Rectangle2D.Double(0, 0, file.width, file.height), t);
        Path2D.Double area = p.clip == null ? null : new Path2D.Double(wireframePath(outline), transform);
        if (sink == null) {
            addItem(FILL, area == null || p.clipInverted ? edges : area, color);
            return frame;
        }
        BufferedImage picture = pictures.picture(file, p, color, background);
        if (picture == null) {
            return without;
        }
        t.preConcatenate(view);
        t.scale((double) file.width / picture.getWidth(), (double) file.height / picture.getHeight());
        if (area != null) {
            area.setWindingRule(Path2D.WIND_EVEN_ODD);
            area.transform(view);
            if (p.clipInverted) {
                area.append(new Rectangle2D.Double(-1.0, -1.0, imgW + 2.0, imgH + 2.0), false);
            }
            sink.clip(area);
        }
        sink.picture(picture, t);
        if (area != null) {
            sink.unclip();
        }
        return frame;
    }

    private void addPrimitive(Entity e, Placement at, Color color) {
        if (at.plan == null) {
            modelView.add(e, at, color);
            return;
        }
        AffineTransform transform = at.plan;
        if (e instanceof Hatch) {
            addHatch((Hatch) e, transform, color);
            return;
        }
        if (e instanceof MText) {
            addMText((MText) e, transform, color);
            return;
        }
        if (e instanceof Wipeout && ((Wipeout) e).masks) {
            Path2D.Double area = new Path2D.Double(Path2D.WIND_EVEN_ODD);
            area.append(wireframePath((Wipeout) e), false);
            area.transform(transform);
            addItem(FILL, area, background);
        }
        if (e instanceof Wipeout && !((Wipeout) e).frame) {
            return;
        }
        int kind = STROKE;
        Path2D.Double path = null;
        if (e instanceof Line) {
            Line l = (Line) e;
            path = new Path2D.Double();
            path.moveTo(l.start[0], l.start[1]);
            path.lineTo(l.end[0], l.end[1]);
        } else if (e instanceof Circle) {
            path = circlePath((Circle) e);
        } else if (e instanceof Ellipse) {
            path = ellipsePath((Ellipse) e);
        } else if (e instanceof LwPolyline) {
            path = polylinePath((LwPolyline) e);
        } else if (e instanceof Spline) {
            path = splinePath((Spline) e);
        } else if (e instanceof Leader) {
            List<double[]> points = new ArrayList<>();
            for (double[] p : ((Leader) e).points) {
                points.add(p);
            }
            path = polygon(isCurved((Leader) e)
                    ? Curves.leader(((Leader) e).points, ((Leader) e).endTangent) : points, false);
        } else if (e instanceof Viewport) {
            Viewport v = (Viewport) e;
            if (v.clip == null) {               // the entity that is the edge is drawn by itself
                path = new Path2D.Double(new Rectangle2D.Double(v.center[0] - v.width / 2, v.center[1] - v.height / 2,
                        v.width, v.height));
            }
        } else if (e instanceof ShapeFigure) {
            path = shapePath((ShapeFigure) e);
        } else if (e instanceof Point) {
            // a zero length segment : a dot of the line width
            Point p = (Point) e;
            path = new Path2D.Double();
            path.moveTo(p.position[0], p.position[1]);
            path.lineTo(p.position[0], p.position[1]);
        } else if (e instanceof Face3d || e instanceof PolyfaceMesh || e instanceof PolygonMesh) {
            path = planPath(edges(e));
        } else if (e instanceof Wireframe) {
            path = wireframePath((Wireframe) e);
            kind = ((Wireframe) e).filled ? FILL : STROKE;
        } else if (e instanceof Polyline) {
            path = oldPolylinePath((Polyline) e);
        } else if (e instanceof Solid) {
            Solid s = (Solid) e;
            List<double[]> points = new ArrayList<>();
            points.add(s.corners[0]);
            points.add(s.corners[1]);
            points.add(s.corners[3]);
            points.add(s.corners[2]);
            path = polygon(points, true);
            path.transform(new Ocs(s.extrusion).toAffine(s.elevation));
            kind = FILL;
        } else if (e instanceof Text) {
            Path2D.Double[] parts = textPath((Text) e);
            if (parts == null) {
                return;
            }
            path = parts[0];
            if (fontOf((Text) e).isStroked()) {
                path.append(parts[1], false);
            } else {
                kind = FILL;
                if (parts[1].getCurrentPoint() != null) {
                    parts[1].transform(transform);
                    addItem(STROKE, parts[1], color);
                }
            }
        }
        if (path == null) {
            return;
        }
        path.transform(transform);
        Item item = addItem(kind, path, color, false);
        if (item == null || kind != STROKE) {
            return;
        }
        double size = Math.sqrt(Math.abs(transform.getDeterminant()));
        if (dash != null && hasLinetype(e)) {
            // the pattern does not grow with a block reference
            item.linetype = dash;
            item.dashScale = dashScale;
            item.frame = transform;
            item.round = e instanceof Circle && !(e instanceof Arc) || e instanceof Ellipse && isFull((Ellipse) e);
            if (e instanceof LwPolyline) {
                LwPolyline p = (LwPolyline) e;
                item.dashThrough = (p.flag & LwPolyline.FLAG_PLINEGEN) != 0;
                item.round = item.dashThrough && p.isClosed();
                item.along = along(java.util.Arrays.asList(p.points), i -> i < p.bulges.length ? p.bulges[i] : 0.0,
                        p.isClosed(), item.dashThrough, new Ocs(p.extrusion).toAffine(p.elevation), transform);
            } else if (e instanceof Polyline) {
                Polyline p = (Polyline) e;
                item.dashThrough = p.plinegen;
                item.round = p.plinegen && p.closed;
                item.along = along(p.points, i -> p.bulges.get(i), p.closed, p.plinegen,
                        new Ocs(p.extrusion).toAffine(p.elevation), transform);
            }
        }
        addWidth(item, e, transform, size);
        if (sink != null) {
            emit(item);
        }
    }

    static boolean hasLinetype(Entity e) {
        return e instanceof Line || e instanceof Circle || e instanceof Ellipse || e instanceof LwPolyline
                || e instanceof Polyline && !((Polyline) e).threeD || e instanceof Spline || e instanceof Leader;
    }

    /** The width of a polyline: constant as {@link Item#width}, changing as {@link Item#taper}. */
    private void addWidth(Item item, Entity e, AffineTransform transform, double size) {
        double[][] points;
        double[][] widths;
        double[] bulges;
        boolean closed;
        AffineTransform toWorld = new AffineTransform(transform);
        if (e instanceof LwPolyline) {
            LwPolyline p = (LwPolyline) e;
            points = p.points;
            bulges = p.bulges;
            closed = p.isClosed();
            widths = p.widths;
            if (widths == null || widths.length == 0) {
                if (!(p.constWidth > 0.0)) {
                    return;
                }
                widths = new double[points.length][];
                java.util.Arrays.fill(widths, new double[] { p.constWidth, p.constWidth });
            }
            toWorld.concatenate(new Ocs(p.extrusion).toAffine(p.elevation));
        } else if (e instanceof Polyline && !((Polyline) e).widths.isEmpty()) {
            Polyline p = (Polyline) e;
            points = p.points.toArray(new double[0][]);
            widths = p.widths.toArray(new double[0][]);
            bulges = new double[points.length];
            for (int i = 0; i < bulges.length; i++) {
                bulges[i] = p.bulges.get(i);
            }
            closed = p.closed;
            toWorld.concatenate(new Ocs(p.extrusion).toAffine(p.elevation));
        } else {
            return;
        }
        int segments = Math.min(closed ? points.length : points.length - 1, widths.length);
        double constant = segments > 0 ? widths[0][0] : 0.0;
        double widest = 0.0;
        boolean same = true;
        for (int i = 0; i < segments; i++) {
            same &= widths[i][0] == constant && widths[i][1] == constant;
            widest = Math.max(widest, Math.max(widths[i][0], widths[i][1]));
        }
        widest *= size;
        if (!(widest > 0.0) || Double.isInfinite(widest)) {
            return;
        }
        if (sink == null) {
            Rectangle2D b = item.shape.getBounds2D();
            bounds.add(b.getMinX() - widest / 2, b.getMinY() - widest / 2);
            bounds.add(b.getMaxX() + widest / 2, b.getMaxY() + widest / 2);
            return;
        }
        if (same) {
            item.width = widest;
            return;
        }
        Path2D.Double area = new Path2D.Double(Path2D.WIND_NON_ZERO);
        for (int i = 0; i < segments; i++) {
            double[] a = points[i];
            double[] b = points[(i + 1) % points.length];
            double bulge = i < bulges.length ? bulges[i] : 0.0;
            List<double[]> line = new ArrayList<>();
            line.add(a);
            if (bulge == 0.0 || (a[0] == b[0] && a[1] == b[1])) {
                line.add(b);
            } else {
                line.addAll(Curves.bulge(a[0], a[1], b[0], b[1], bulge));
            }
            int n = line.size() - 1;
            for (int k = 0; k < n; k++) {
                double[] p = line.get(k), q = line.get(k + 1);
                double length = Math.hypot(q[0] - p[0], q[1] - p[1]);
                if (length == 0.0) {
                    continue;
                }
                double nx = -(q[1] - p[1]) / length / 2, ny = (q[0] - p[0]) / length / 2;
                double w0 = widths[i][0] + (widths[i][1] - widths[i][0]) * k / n;
                double w1 = widths[i][0] + (widths[i][1] - widths[i][0]) * (k + 1) / n;
                area.moveTo(p[0] + nx * w0, p[1] + ny * w0);
                area.lineTo(q[0] + nx * w1, q[1] + ny * w1);
                area.lineTo(q[0] - nx * w1, q[1] - ny * w1);
                area.lineTo(p[0] - nx * w0, p[1] - ny * w0);
                area.closePath();
            }
        }
        area.transform(toWorld);
        item.taper = area;
    }

    Item addItem(int kind, Shape shape, Color color) {
        return addItem(kind, shape, color, true);
    }

    /** @param emitStroke false when the caller completes and draws an item of STROKE itself */
    private Item addItem(int kind, Shape shape, Color color, boolean emitStroke) {
        Rectangle2D b = shape.getBounds2D();
        if (Double.isNaN(b.getX()) || Double.isNaN(b.getY()) || Double.isNaN(b.getWidth()) || Double.isNaN(b.getHeight())
                || Double.isInfinite(b.getX()) || Double.isInfinite(b.getY())
                || Double.isInfinite(b.getWidth()) || Double.isInfinite(b.getHeight())) {
            return null;
        }
        Item item = new Item();
        item.kind = kind;
        item.shape = shape;
        item.color = color;
        item.weight = lineWidth();
        if (sink == null) {
            if (clipBounds != null) {
                b = b.createIntersection(clipBounds);
                if (b.getWidth() < 0.0 || b.getHeight() < 0.0) {
                    return null;                // nothing of it is seen
                }
            }
            itemCount++;
            if (bounds == null) {
                bounds = (Rectangle2D) b.clone();
            } else {
                bounds.add(b);
            }
        } else if (kind != PATTERN && (emitStroke || kind != STROKE)) {
            emit(item);                         // a pattern item is drawn once its hatch is set
        }
        return item;
    }

    private static Path2D.Double polygon(List<double[]> points, boolean close) {
        if (points.isEmpty()) {
            return null;
        }
        Path2D.Double path = new Path2D.Double();
        append(path, points, true);
        if (close) {
            path.closePath();
        }
        return path;
    }

    private static void append(Path2D path, List<double[]> points, boolean moveToFirst) {
        for (int i = 0; i < points.size(); i++) {
            double[] p = points.get(i);
            if (i == 0 && moveToFirst) {
                path.moveTo(p[0], p[1]);
            } else {
                path.lineTo(p[0], p[1]);
            }
        }
    }

    private Path2D.Double circlePath(Circle c) {
        double start = 0.0;
        double sweep = 2.0 * Math.PI;
        if (c instanceof Arc) {
            Arc a = (Arc) c;
            start = a.startAngle;
            sweep = Curves.ccwSweep(a.startAngle, a.endAngle);
        }
        Path2D.Double path = polygon(Curves.arc(c.center[0], c.center[1], c.radius, start, sweep), !(c instanceof Arc));
        path.transform(new Ocs(c.extrusion).toAffine(c.center[2]));
        return path;
    }

    // all in WCS : the minor axis is (extrusion x major axis) * ratio
    private Path2D.Double ellipsePath(Ellipse e) {
        double[] n = e.extrusion;
        double len = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        if (len == 0.0) {
            n = new double[] { 0.0, 0.0, 1.0 };
            len = 1.0;
        }
        double[] m = e.majorAxis;
        double minorX = (n[1] * m[2] - n[2] * m[1]) / len * e.ratio;
        double minorY = (n[2] * m[0] - n[0] * m[2]) / len * e.ratio;
        double sweep = Curves.ccwSweep(e.startParam, e.endParam);
        return polygon(Curves.ellipse(e.center[0], e.center[1], m[0], m[1], minorX, minorY, e.startParam, sweep), isFull(e));
    }

    private static boolean isFull(Ellipse e) {
        return Math.abs(Curves.ccwSweep(e.startParam, e.endParam) - 2.0 * Math.PI) < 1e-9;
    }

    private Path2D.Double polylinePath(LwPolyline p) {
        int n = p.points.length;
        if (n == 0) {
            return null;
        }
        Path2D.Double path = new Path2D.Double();
        path.moveTo(p.points[0][0], p.points[0][1]);
        int segments = p.isClosed() ? n : n - 1;
        for (int i = 0; i < segments; i++) {
            double[] a = p.points[i];
            double[] b = p.points[(i + 1) % n];
            double bulge = i < p.bulges.length ? p.bulges[i] : 0.0;
            if (bulge == 0.0 || (a[0] == b[0] && a[1] == b[1])) {
                path.lineTo(b[0], b[1]);
            } else {
                append(path, Curves.bulge(a[0], a[1], b[0], b[1], bulge), false);
            }
        }
        path.transform(new Ocs(p.extrusion).toAffine(p.elevation));
        return path;
    }

    /**
     * A polyline as a linetype is laid along it (settled on the samples). When the linetype goes on through
     * the vertices, a closed one starts at its second vertex. Otherwise the segments are taken one by one,
     * a clockwise arc from its end.
     */
    static Path2D.Double along(List<double[]> points, java.util.function.IntToDoubleFunction bulges,
            boolean closed, boolean through, AffineTransform ocs, AffineTransform transform) {
        int n = points.size();
        int segments = closed ? n : n - 1;
        Path2D.Double path = new Path2D.Double();
        for (int k = 0; k < segments; k++) {
            int i = through && closed ? (k + 1) % n : k;
            double[] a = points.get(i), b = points.get((i + 1) % n);
            double bulge = bulges.applyAsDouble(i);
            if (a[0] == b[0] && a[1] == b[1]) {
                continue;
            }
            boolean back = bulge < 0.0 && !through;
            double[] from = back ? b : a, to = back ? a : b;
            if (!through || path.getCurrentPoint() == null) {
                path.moveTo(from[0], from[1]);
            }
            if (bulge == 0.0) {
                path.lineTo(to[0], to[1]);
            } else {
                append(path, Curves.bulge(from[0], from[1], to[0], to[1], back ? -bulge : bulge), false);
            }
        }
        path.transform(ocs);
        path.transform(transform);
        return path;
    }

    // the wires of an ACIS entity in plan view; a wire of one point is a dot
    private static Path2D.Double wireframePath(Wireframe w) {
        return planPath(w.wires);
    }

    private static Path2D.Double planPath(List<double[][]> wires) {
        Path2D.Double path = new Path2D.Double();
        for (double[][] wire : wires) {
            path.moveTo(wire[0][0], wire[0][1]);
            for (int i = wire.length == 1 ? 0 : 1; i < wire.length; i++) {
                path.lineTo(wire[i][0], wire[i][1]);
            }
        }
        return path.getCurrentPoint() == null ? null : path;
    }

    /** The visible edges of a 3DFACE, a polyface mesh or a polygon mesh, WCS. */
    static List<double[][]> edges(Entity e) {
        List<double[][]> edges = new ArrayList<>();
        if (e instanceof Face3d) {
            Face3d f = (Face3d) e;
            for (int i = 0; i < 4; i++) {       // bit i of invisibleEdges hides the edge that starts at corner i
                if ((f.invisibleEdges & (1 << i)) == 0) {
                    edges.add(new double[][] { f.corners[i], f.corners[(i + 1) % 4] });
                }
            }
        } else if (e instanceof PolyfaceMesh) {
            addPolyfaceEdges((PolyfaceMesh) e, edges);
        } else {
            addPolygonMeshEdges((PolygonMesh) e, edges);
        }
        return edges;
    }

    // old-style POLYLINE : a 2D one is in OCS at its elevation and may have bulges, a 3D one is in WCS
    private Path2D.Double oldPolylinePath(Polyline p) {
        int n = p.points.size();
        if (n == 0) {
            return null;
        }
        Path2D.Double path = new Path2D.Double();
        double[] first = p.points.get(0);
        path.moveTo(first[0], first[1]);
        int segments = p.closed ? n : n - 1;
        for (int i = 0; i < segments; i++) {
            double[] a = p.points.get(i);
            double[] b = p.points.get((i + 1) % n);
            double bulge = p.threeD ? 0.0 : p.bulges.get(i);
            if (bulge == 0.0 || (a[0] == b[0] && a[1] == b[1])) {
                path.lineTo(b[0], b[1]);
            } else {
                append(path, Curves.bulge(a[0], a[1], b[0], b[1], bulge), false);
            }
        }
        if (!p.threeD) {
            path.transform(new Ocs(p.extrusion).toAffine(p.elevation));
        }
        return path;
    }

    // a negative vertex index hides the edge that starts there
    private static void addPolyfaceEdges(PolyfaceMesh m, List<double[][]> edges) {
        for (int[] face : m.faces) {
            int count = 0;
            while (count < 4 && face[count] != 0) {
                count++;
            }
            for (int i = 0; i < count && count > 1; i++) {
                int from = Math.abs(face[i]) - 1;
                int to = Math.abs(face[(i + 1) % count]) - 1;
                if (face[i] < 0 || from >= m.vertices.size() || to >= m.vertices.size()) {
                    continue;
                }
                double[] a = m.vertices.get(from);
                double[] b = m.vertices.get(to);
                edges.add(new double[][] { a, b });
            }
        }
    }

    private static void addPolygonMeshEdges(PolygonMesh g, List<double[][]> edges) {
        if (g.m < 1 || g.n < 1 || (long) g.m * g.n != g.vertices.size()) {
            return;
        }
        for (int i = 0; i < g.m; i++) {
            for (int j = 0; j < g.n; j++) {
                double[] a = g.vertices.get(i * g.n + j);
                if (j + 1 < g.n || g.nClosed) {
                    double[] b = g.vertices.get(i * g.n + (j + 1) % g.n);
                    edges.add(new double[][] { a, b });
                }
                if (i + 1 < g.m || g.mClosed) {
                    double[] b = g.vertices.get((i + 1) % g.m * g.n + j);
                    edges.add(new double[][] { a, b });
                }
            }
        }
    }

    TextFont fontOf(Text t) {
        if (t.style != null) {
            io.dwg.render.model.TextStyle s = t.style;
            return styleFonts.computeIfAbsent(s.fontFamily + '|' + s.fontFile + '|' + s.bigFontFile + '|' + s.bold
                    + '|' + s.italic, k -> fonts.font(s, charset));
        }
        return styleFonts.computeIfAbsent(t.styleHandle, h -> fonts.font(drawing.textStyles.get(h), charset));
    }

    private TextFont fontOf(MText m) {
        return styleFonts.computeIfAbsent(m.styleHandle, h -> fonts.font(drawing.textStyles.get(h), charset));
    }

    /** The font of a code in an MTEXT: a shape font file or a TrueType family. */
    private TextFont codeFont(MText m, String name, String bigFont, boolean shape, boolean bold, boolean italic) {
        if (!shape) {
            return fonts.trueType(name, name, bold, italic);
        }
        io.dwg.render.model.TextStyle style = drawing.textStyles.get(m.styleHandle);
        String big = !bigFont.isEmpty() || style == null ? bigFont : style.bigFontFile;
        return styleFonts.computeIfAbsent(name + '|' + big, k -> fonts.font(name, big, charset));
    }

    /** The letters of a text and the lines at them ({@code %%u}, {@code %%o}, {@code %%k}), or null for none. */
    private Path2D.Double[] textPath(Text t) {
        return textPath(t, new Ocs(t.extrusion).toAffine(t.elevation));
    }

    /** @param place from the plane of the text; changed */
    Path2D.Double[] textPath(Text t, AffineTransform place) {
        String s = TextShapes.plain(t.text);
        if (s.trim().isEmpty() || !(t.height > 0.0)) {
            return null;
        }
        boolean atInsertion = (t.hAlign == 0 && t.vAlign == 0) || t.hAlign == 3 || t.hAlign == 5;
        double[] at = atInsertion ? t.insertion : t.alignment;
        Path2D.Double[] parts = TextShapes.aligned(fontOf(t), t.text, t.height, t.widthFactor, t.oblique, atInsertion ? 0 : t.hAlign, atInsertion ? 0 : t.vAlign);
        place.translate(at[0], at[1]);
        place.rotate(t.rotation);
        if (t.lowered != 0.0) {
            Rectangle2D ink = TextShapes.ink(parts[0]);
            place.translate(0.0, ink == null ? 0.0 : -t.lowered * ink.getHeight());
        }
        parts[0].transform(place);
        parts[1].transform(place);
        return parts;
    }

    /** The text of an MTEXT in WCS, in pieces of one color. */
    private List<MTextLayout.Piece> mtextPieces(MText m) {
        return mtextPieces(m, null);
    }

    private List<MTextLayout.Piece> mtextPieces(MText m, double[] extent) {
        AffineTransform place = AffineTransform.getTranslateInstance(m.insertion[0], m.insertion[1]);
        if (m.xAxis[0] != 0.0 || m.xAxis[1] != 0.0) {
            place.rotate(Math.atan2(m.xAxis[1], m.xAxis[0]));
        }
        return mtextPieces(m, extent, place);
    }

    /** @param place from the insertion point and the direction of the text */
    List<MTextLayout.Piece> mtextPieces(MText m, double[] extent, AffineTransform place) {
        if (!(m.height > 0.0)) {
            return new ArrayList<>();
        }
        io.dwg.render.model.TextStyle style = drawing.textStyles.get(m.styleHandle);
        List<MTextLayout.Piece> pieces = MTextLayout.layout(fontOf(m),
                (name, big, shape, bold, italic) -> codeFont(m, name, big, shape, bold, italic), m.text, m.height,
                style == null ? 1.0 : style.widthFactor, style == null ? 0.0 : style.oblique, m.attachment, m.rectWidth,
                m.spacingStyle, m.spacingFactor, m.direction == MText.SIDEWAYS, extent);
        for (MTextLayout.Piece piece : pieces) {
            piece.path.transform(place);
        }
        return pieces;
    }

    /** All pieces in one, or null without any. */
    static Path2D.Double joined(List<MTextLayout.Piece> pieces) {
        if (pieces.isEmpty()) {
            return null;
        }
        Path2D.Double all = new Path2D.Double();
        for (MTextLayout.Piece piece : pieces) {
            all.append(piece.path, false);
        }
        return all;
    }

    private void addMText(MText m, AffineTransform transform, Color color) {
        List<MTextLayout.Piece> pieces = mtextPieces(m);
        if (!pieces.isEmpty() && sink != null && m.backgroundFlags != 0) {
            addTextBackground(m, joined(pieces), transform, color);
        }
        for (MTextLayout.Piece piece : pieces) {
            piece.path.transform(transform);
            addItem(piece.stroked ? STROKE : FILL, piece.path, piece.color == MTextLayout.OWN_COLOR ? color
                    : colorOf(resolve(piece.color, codeLayer, codeColor)));
        }
    }

    /** The background and the frame of an MTEXT: round its text ({@code text}, in WCS), turned with it. */
    private void addTextBackground(MText m, Path2D text, AffineTransform transform, Color color) {
        AffineTransform turn = AffineTransform.getTranslateInstance(m.insertion[0], m.insertion[1]);
        turn.rotate(Math.atan2(m.xAxis[1], m.xAxis[0]));
        AffineTransform back = AffineTransform.getRotateInstance(-Math.atan2(m.xAxis[1], m.xAxis[0]));
        back.translate(-m.insertion[0], -m.insertion[1]);
        turn.preConcatenate(transform);
        drawTextBackground(m, turn.createTransformedShape(textBox(m, back.createTransformedShape(text).getBounds2D())), color);
    }

    /** The edge of the background of an MTEXT whose letters cover {@code b}, from its insertion point and direction. */
    static Rectangle2D textBox(MText m, Rectangle2D b) {
        double gap = (m.backgroundScale - 1.0) * m.height;
        double x = b.getX(), w = b.getWidth();
        if (m.rectWidth > 0.0) {
            w = m.rectWidth;
            x = -w * (m.attachment >= 1 && m.attachment <= 9 ? (m.attachment - 1) % 3 : 0) / 2.0;
        }
        return new Rectangle2D.Double(x - gap, b.getY() - gap, w + 2 * gap, b.getHeight() + 2 * gap);
    }

    void drawTextBackground(MText m, Shape box, Color color) {
        if ((m.backgroundFlags & (MText.BACKGROUND | MText.BACKGROUND_WINDOW)) != 0) {
            sink.fill(view.createTransformedShape(box), (m.backgroundFlags & MText.BACKGROUND_WINDOW) != 0 ? background
                    : colorOf(m.backgroundColor));
        }
        if ((m.backgroundFlags & MText.FRAME) != 0) {
            sink.draw(view.createTransformedShape(box), color, lineWidth());
        }
    }

    /** The area of a hatch in its plane, or null. */
    Path2D.Double hatchArea(Hatch h) {
        Path2D.Double area = new Path2D.Double(Path2D.WIND_EVEN_ODD);
        for (Hatch.Loop loop : h.loops) {
            List<double[]> points = loopPoints(loop);
            if (points.size() > 1) {
                append(area, points, true);
                area.closePath();
            }
        }
        return area.getCurrentPoint() == null ? null : area;
    }

    private void addHatch(Hatch h, AffineTransform transform, Color color) {
        Path2D.Double area = hatchArea(h);
        if (area == null) {
            return;
        }
        AffineTransform toWorld = new AffineTransform(transform);
        toWorld.concatenate(new Ocs(h.extrusion).toAffine(h.elevation));
        Shape world = toWorld.createTransformedShape(area);
        if (h.gradient != null) {
            addItem(FILL, world, colorOf(h.gradient[0]));
            if (sink != null) {
                drawGradient(h, view.createTransformedShape(world), s -> s);
            }
        } else if (h.solidFill) {
            addItem(FILL, world, color);
        } else if (h.pattern.isEmpty()) {
            addItem(STROKE, world, color);
        } else {
            Item item = addItem(PATTERN, world, color);
            if (item != null) {
                item.hatch = h;
                item.area = area;
                item.toWorld = toWorld;
                if (sink != null) {
                    emit(item);
                }
            }
        }
    }

    /**
     * A gradient (spec §20.4.75, group 470) over the area already filled with its first color:
     * areas getting smaller, each a step nearer to the second color. CYLINDER and SPHERICAL have
     * the second color in the middle, HEMISPHERICAL at the lower edge, the others at the far edge;
     * the INV names swap the colors. The shapes of CURVED and HEMISPHERICAL are approximations.
     *
     * @param shape the area, y down
     */
    void drawGradient(Hatch h, Shape shape, java.util.function.UnaryOperator<Shape> toOutput) {
        java.awt.geom.Area area = new java.awt.geom.Area(shape);
        AffineTransform turn = AffineTransform.getRotateInstance(h.gradientAngle);   // y is down here
        Rectangle2D b = turn.createTransformedShape(area).getBounds2D();
        AffineTransform back = AffineTransform.getRotateInstance(-h.gradientAngle);
        String name = h.gradientName.toUpperCase(java.util.Locale.ROOT);
        boolean inverted = name.startsWith("INV");
        if (inverted) {
            name = name.substring(3);
        }
        Color from = colorOf(h.gradient[inverted ? 1 : 0]), to = colorOf(h.gradient[inverted ? 0 : 1]);
        double w = b.getWidth(), y = b.getHeight();
        for (int i = 0; i < GRADIENT_STEPS; i++) {
            double t = (double) i / GRADIENT_STEPS;
            Shape part;
            if (name.equals("CYLINDER")) {
                part = new Rectangle2D.Double(b.getX() + w * t / 2, b.getY(), w * (1 - t), y);
            } else if (name.equals("SPHERICAL") || name.equals("HEMISPHERICAL")) {
                double k = (1 - t) * Math.sqrt(2), down = name.equals("SPHERICAL") ? y / 2 : y;
                double rx = w / 2 * k, ry = (name.equals("SPHERICAL") ? y / 2 : y) * k;
                part = new java.awt.geom.Ellipse2D.Double(b.getCenterX() - rx, b.getY() + down - ry, 2 * rx, 2 * ry);
            } else {
                part = new Rectangle2D.Double(b.getX() + w * t, b.getY(), w * (1 - t), y);
            }
            double c = (i + 0.5) / GRADIENT_STEPS;
            Color step = new Color((int) Math.round(from.getRed() + (to.getRed() - from.getRed()) * c),
                    (int) Math.round(from.getGreen() + (to.getGreen() - from.getGreen()) * c),
                    (int) Math.round(from.getBlue() + (to.getBlue() - from.getBlue()) * c));
            if (i == 0) {
                sink.fill(toOutput.apply(area), step);
                continue;
            }
            java.awt.geom.Area a = new java.awt.geom.Area(back.createTransformedShape(part));
            a.intersect(area);
            sink.fill(toOutput.apply(a), step);
        }
    }

    private List<double[]> loopPoints(Hatch.Loop loop) {
        List<double[]> points = new ArrayList<>();
        if (loop.polyline) {
            int n = loop.vertices.length;
            for (int i = 0; i < n; i++) {
                double[] a = loop.vertices[i];
                double[] b = loop.vertices[(i + 1) % n];
                points.add(a);
                if (a[2] != 0.0 && (a[0] != b[0] || a[1] != b[1]) && (i < n - 1 || loop.closed)) {
                    List<double[]> arc = Curves.bulge(a[0], a[1], b[0], b[1], a[2]);
                    points.addAll(arc.subList(0, arc.size() - 1));
                }
            }
            return points;
        }
        for (Hatch.Edge e : loop.edges) {
            double[] v = e.v;
            switch (e.type) {
            case Hatch.Edge.LINE:
                points.add(new double[] { v[0], v[1] });
                points.add(new double[] { v[2], v[3] });
                break;
            case Hatch.Edge.ARC: {
                // a clockwise arc stores its angles mirrored about the X axis
                double sweep = Curves.ccwSweep(v[3], v[4]);
                points.addAll(Curves.arc(v[0], v[1], v[2], e.ccw ? v[3] : -v[3], e.ccw ? sweep : -sweep));
                break;
            }
            case Hatch.Edge.ELLIPSE: {
                double sweep = Curves.ccwSweep(v[5], v[6]);
                points.addAll(Curves.ellipse(v[0], v[1], v[2], v[3], -v[3] * v[4], v[2] * v[4],
                        e.ccw ? v[5] : -v[5], e.ccw ? sweep : -sweep));
                break;
            }
            default: {
                double[] weights = null;
                if (e.rational) {
                    weights = new double[e.controlPoints.length];
                    for (int i = 0; i < weights.length; i++) {
                        weights[i] = e.controlPoints[i][2];
                    }
                }
                points.addAll(Curves.nurbs(e.degree, e.knots, e.controlPoints, weights));
                break;
            }
            }
        }
        return points;
    }

    // pattern lines of a hatch, clipped to its boundary
    private void drawPattern(Canvas g, AffineTransform view, Item item) {
        AffineTransform full = new AffineTransform(view);
        full.concatenate(item.toWorld);
        Path2D.Double lines = patternLines(item.hatch, item.area.getBounds2D(), Math.sqrt(Math.abs(full.getDeterminant())));
        Shape device = view.createTransformedShape(item.shape);
        if (lines == null) {
            g.fill(device, faint(item.color));
            return;
        }
        g.drawClipped(full.createTransformedShape(lines), device, item.color, item.weight);
    }

    /** What stands for a pattern that is too dense to draw. */
    static Color faint(Color c) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), DENSE_PATTERN_ALPHA);
    }

    /**
     * The lines of a hatch pattern across {@code b}, both in the plane of the hatch; null when they are too dense.
     *
     * @param scale pixels per unit of the plane
     */
    static Path2D.Double patternLines(Hatch hatch, Rectangle2D b, double scale) {
        double[][] corners = {
            { b.getMinX(), b.getMinY() }, { b.getMaxX(), b.getMinY() },
            { b.getMaxX(), b.getMaxY() }, { b.getMinX(), b.getMaxY() } };

        Path2D.Double lines = new Path2D.Double();
        int dashes = 0;
        boolean tooDense = false;
        for (Hatch.PatternLine pl : hatch.pattern) {
            double dx = Math.cos(pl.angle);
            double dy = Math.sin(pl.angle);
            // spacing : the offset between two lines, measured across the line direction
            double spacing = -pl.offsetX * dy + pl.offsetY * dx;
            // shift : the same offset measured along the line direction; it staggers the dashes
            double shift = pl.offsetX * dx + pl.offsetY * dy;
            if (Math.abs(spacing) * scale < MIN_PATTERN_SPACING) {
                tooDense = true;
                break;
            }
            double minAcross = Double.MAX_VALUE, maxAcross = -Double.MAX_VALUE;
            double minAlong = Double.MAX_VALUE, maxAlong = -Double.MAX_VALUE;
            for (double[] c : corners) {
                double across = -(c[0] - pl.x) * dy + (c[1] - pl.y) * dx;
                double along = (c[0] - pl.x) * dx + (c[1] - pl.y) * dy;
                minAcross = Math.min(minAcross, across);
                maxAcross = Math.max(maxAcross, across);
                minAlong = Math.min(minAlong, along);
                maxAlong = Math.max(maxAlong, along);
            }
            long first = (long) Math.ceil(Math.min(minAcross / spacing, maxAcross / spacing));
            long last = (long) Math.floor(Math.max(minAcross / spacing, maxAcross / spacing));
            if (last - first > MAX_PATTERN_LINES) {
                tooDense = true;
                break;
            }
            double period = 0.0;
            for (double d : pl.dashes) {
                period += Math.abs(d);
            }
            boolean continuous = period * scale < 2.0;      // no dashes, or dashes too fine to see
            for (long k = first; k <= last && !tooDense; k++) {
                // the line through (ox, oy); positions along it are measured from that point
                double ox = pl.x + k * pl.offsetX;
                double oy = pl.y + k * pl.offsetY;
                double from = minAlong - k * shift;
                double to = maxAlong - k * shift;
                if (continuous) {
                    lines.moveTo(ox + from * dx, oy + from * dy);
                    lines.lineTo(ox + to * dx, oy + to * dy);
                    continue;
                }
                double t = Math.floor(from / period) * period;
                while (t < to && !tooDense) {
                    for (double d : pl.dashes) {
                        if (d >= 0.0) {
                            lines.moveTo(ox + t * dx, oy + t * dy);
                            lines.lineTo(ox + (t + d) * dx, oy + (t + d) * dy);
                            tooDense = ++dashes > MAX_PATTERN_DASHES;
                        }
                        t += Math.abs(d);
                    }
                }
            }
            if (tooDense) {
                break;
            }
        }

        return tooDense ? null : lines;
    }

    /** AutoCAD color index to RGB. Indexes 10-249 are approximated from the hue/shade pattern of the table. */
    Color colorOf(int aci) {
        if (aci >= 0 && aci < colors.length) {
            Color c = colors[aci];
            if (c == null) {
                c = colors[aci] = newColorOf(aci);
            }
            return c;
        }
        return newColorOf(aci);
    }

    private Color newColorOf(int aci) {
        if ((aci & Entity.TRUE_COLOR) != 0) {
            return new Color(aci & 0xFFFFFF);
        }
        switch (aci) {
        case 1: return new Color(255, 0, 0);
        case 2: return new Color(255, 255, 0);
        case 3: return new Color(0, 255, 0);
        case 4: return new Color(0, 255, 255);
        case 5: return new Color(0, 0, 255);
        case 6: return new Color(255, 0, 255);
        case 8: return new Color(128, 128, 128);
        case 9: return new Color(220, 220, 220);
        default: break;
        }
        if (aci >= 10 && aci <= 249) {
            // 24 hues of 15 degrees, each in 5 shades, full (even) and half (odd) saturated
            int hue = aci / 10 - 1;
            boolean full = aci % 2 == 0;
            int shade = SHADES[aci % 10 / 2];
            return new Color(channel(hue, shade, full), channel(hue - 8, shade, full), channel(hue - 16, shade, full));
        }
        if (aci >= 250 && aci <= 255) {
            int v = GRAYS[aci - 250];
            return new Color(v, v, v);
        }
        return foreground;      // 7 and anything unresolved
    }

    /** The shades of the color indexes 10-249, in hundredths of a color value, and the grays 250-255. */
    private static final int[] SHADES = { 25500, 22100, 18400, 14980, 11475 };
    private static final int[] GRAYS = { 84, 118, 152, 186, 219, 250 };

    /** A color channel {@code steps} of 15 degrees from its pure hue: full up to 60 degrees, none from 120. */
    private static int channel(int steps, int shade, boolean full) {
        int distance = Math.min(Math.floorMod(steps, 24), Math.floorMod(-steps, 24));
        int quarters = Math.max(0, Math.min(4, 8 - distance));
        return shade * (full ? 2 * quarters : 4 + quarters) / 800;
    }

    /** Object coordinate system of an extrusion direction (arbitrary axis algorithm), projected to the X/Y plane. */
    private static class Ocs {
        private final boolean identity;
        private final double axX, axY, ayX, ayY, nX, nY;

        Ocs(double[] n) {
            if (n == null || (n[0] == 0.0 && n[1] == 0.0 && n[2] >= 0.0)) {
                identity = true;
                axX = axY = ayX = ayY = nX = nY = 0.0;
                return;
            }
            identity = false;
            double len = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
            double x = n[0] / len, y = n[1] / len, z = n[2] / len;
            double[] ax;
            if (Math.abs(x) < 1.0 / 64.0 && Math.abs(y) < 1.0 / 64.0) {
                ax = new double[] { z, 0.0, -x };               // Wy x N
            } else {
                ax = new double[] { -y, x, 0.0 };               // Wz x N
            }
            double al = Math.sqrt(ax[0] * ax[0] + ax[1] * ax[1] + ax[2] * ax[2]);
            ax[0] /= al; ax[1] /= al; ax[2] /= al;
            axX = ax[0];
            axY = ax[1];
            ayX = y * ax[2] - z * ax[1];                        // Ay = N x Ax
            ayY = z * ax[0] - x * ax[2];
            nX = x;
            nY = y;
        }

        /** OCS (x, y) at the given OCS z -> X/Y */
        AffineTransform toAffine(double z) {
            if (identity) {
                return new AffineTransform();
            }
            return new AffineTransform(axX, axY, ayX, ayY, z * nX, z * nY);
        }
    }
}
